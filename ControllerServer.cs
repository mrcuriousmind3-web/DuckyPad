using System.Net.WebSockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Microsoft.AspNetCore.Http;

namespace DuckyPad;

internal sealed class ControllerServer : IDisposable
{
    private sealed class ActiveSession
    {
        public required WebSocket Socket { get; init; }
        public required CancellationTokenSource Cts { get; init; }
        public SemaphoreSlim SendLock { get; } = new(1, 1);
        public string ClientLabel { get; init; } = "Phone";
    }

    private readonly object _stateLock = new();
    private readonly VirtualGamepad _gamepad = new();
    private ActiveSession? _activeSession;
    private string _pin = GeneratePin();
    private string _profile = "pc";
    private volatile bool _isPhoneConnected;
    private volatile bool _rumbleForwardingEnabled = true;
    private long _lastRumbleSentMs;
    private byte _lastSentLarge;
    private byte _lastSentSmall;

    public ControllerServer()
    {
        _gamepad.RumbleReceived += OnRumbleReceived;
    }

    public string Pin
    {
        get { lock (_stateLock) return _pin; }
    }

    public bool IsPhoneConnected => _isPhoneConnected;
    public bool IsGamepadReady => _gamepad.IsConnected;
    public string GamepadStatus => _gamepad.Status;

    public string ConnectedClientLabel
    {
        get
        {
            lock (_stateLock)
                return _activeSession?.ClientLabel ?? "Phone";
        }
    }

    public bool RumbleForwardingEnabled
    {
        get => _rumbleForwardingEnabled;
        set => _rumbleForwardingEnabled = value;
    }

    public double HostDeadzone
    {
        get => _gamepad.HostDeadzone;
        set => _gamepad.HostDeadzone = value;
    }

    public string Profile
    {
        get { lock (_stateLock) return _profile; }
    }

    public GamepadSnapshot GetSnapshot() => _gamepad.GetSnapshot();

    public string RegeneratePin()
    {
        ActiveSession? previous;
        string nextPin;
        lock (_stateLock)
        {
            nextPin = GeneratePin();
            _pin = nextPin;
            previous = _activeSession;
            _activeSession = null;
        }
        if (previous is not null)
        {
            try { previous.Cts.Cancel(); } catch { }
            try
            {
                if (previous.Socket.State == WebSocketState.Open)
                    _ = previous.Socket.CloseAsync(WebSocketCloseStatus.NormalClosure, "Pairing PIN regenerated.", CancellationToken.None);
            }
            catch { }
        }
        return nextPin;
    }

    public bool TryConnectGamepad() => _gamepad.TryConnect();

    public async Task HandleAsync(HttpContext context)
    {
        if (!context.WebSockets.IsWebSocketRequest)
        {
            context.Response.StatusCode = StatusCodes.Status400BadRequest;
            await context.Response.WriteAsync("WebSocket connection required.");
            return;
        }

        using var socket = await context.WebSockets.AcceptWebSocketAsync();
        using var pairTimeoutCts = CancellationTokenSource.CreateLinkedTokenSource(context.RequestAborted);
        pairTimeoutCts.CancelAfter(TimeSpan.FromSeconds(5));

        string? hello;
        try
        {
            hello = await ReceiveTextAsync(socket, pairTimeoutCts.Token);
        }
        catch (OperationCanceledException)
        {
            return;
        }
        catch (WebSocketException)
        {
            return;
        }

        if (!TryValidatePairMessage(hello, out var clientLabel))
        {
            if (socket.State == WebSocketState.Open)
            {
                try
                {
                    await SendJsonUnsafeAsync(socket, new { type = "error", message = "That PIN is not correct." }, context.RequestAborted);
                    await socket.CloseAsync(
                        WebSocketCloseStatus.PolicyViolation,
                        "Incorrect pairing PIN.",
                        context.RequestAborted);
                }
                catch { }
            }
            return;
        }

        using var sessionCts = CancellationTokenSource.CreateLinkedTokenSource(context.RequestAborted);
        var session = new ActiveSession
        {
            Socket = socket,
            Cts = sessionCts,
            ClientLabel = clientLabel
        };

        ActiveSession? replaced;
        lock (_stateLock)
        {
            replaced = _activeSession;
            _activeSession = session;
            _isPhoneConnected = true;
        }

        if (replaced is not null)
        {
            try { replaced.Cts.Cancel(); } catch { }
            try
            {
                if (replaced.Socket.State == WebSocketState.Open)
                    _ = replaced.Socket.CloseAsync(WebSocketCloseStatus.NormalClosure, "Replaced by a newer connection.", CancellationToken.None);
            }
            catch { }
            _gamepad.Reset();
        }

        try
        {
            await SendJsonAsync(session, new
            {
                type = "paired",
                host = "windows",
                hostName = Environment.MachineName,
                wifiOnly = false,
                profile = Profile,
                gamepadReady = IsGamepadReady,
                gamepadStatus = GamepadStatus,
                supportsRumble = true,
                supportsAnalog = true
            }, sessionCts.Token);

            while (socket.State == WebSocketState.Open && !sessionCts.IsCancellationRequested)
            {
                var message = await ReceiveTextAsync(socket, sessionCts.Token);
                if (message is null) break;
                if (await TryHandlePingAsync(message, session, sessionCts.Token)) continue;
                ProcessMessage(message);
            }
        }
        catch (WebSocketException)
        {
            // The phone closed the app or switched networks.
        }
        catch (OperationCanceledException)
        {
            // The connection was interrupted or replaced by a new reconnect.
        }
        finally
        {
            var wasCurrent = false;
            lock (_stateLock)
            {
                if (ReferenceEquals(_activeSession, session))
                {
                    _activeSession = null;
                    _isPhoneConnected = false;
                    wasCurrent = true;
                }
            }
            if (wasCurrent)
                ReleaseAllControls();
            session.SendLock.Dispose();
        }
    }

    private void OnRumbleReceived(byte largeMotor, byte smallMotor)
    {
        if (!_rumbleForwardingEnabled || !_isPhoneConnected) return;

        var now = Environment.TickCount64;
        var stopping = largeMotor == 0 && smallMotor == 0;
        var wasRunning = _lastSentLarge > 0 || _lastSentSmall > 0;
        if (!stopping && now - _lastRumbleSentMs < 40 && Math.Abs(largeMotor - _lastSentLarge) < 20 && Math.Abs(smallMotor - _lastSentSmall) < 20)
            return;
        if (stopping && !wasRunning)
            return;

        ActiveSession? session;
        lock (_stateLock) session = _activeSession;
        if (session is null || session.Socket.State != WebSocketState.Open) return;

        _lastRumbleSentMs = now;
        _lastSentLarge = largeMotor;
        _lastSentSmall = smallMotor;

        _ = Task.Run(async () =>
        {
            try
            {
                await SendJsonAsync(session, new
                {
                    type = "rumble",
                    large = largeMotor,
                    small = smallMotor
                }, session.Cts.Token);
            }
            catch { }
        });
    }

    private bool TryValidatePairMessage(string? message, out string clientLabel)
    {
        clientLabel = "Phone";
        if (string.IsNullOrWhiteSpace(message)) return false;

        try
        {
            using var document = JsonDocument.Parse(message);
            var root = document.RootElement;
            if (!root.TryGetProperty("type", out var type)
                || type.GetString() != "pair"
                || !root.TryGetProperty("pin", out var pin)
                || !string.Equals(pin.GetString(), Pin, StringComparison.Ordinal))
            {
                return false;
            }

            if (root.TryGetProperty("client", out var clientElement) && clientElement.ValueKind == JsonValueKind.String)
            {
                clientLabel = clientElement.GetString() switch
                {
                    "android" => "Android app",
                    "web" => "Web / Safari",
                    _ => "Phone"
                };
            }
            return true;
        }
        catch (JsonException)
        {
            return false;
        }
    }

    private static async Task<bool> TryHandlePingAsync(
        string message, ActiveSession session, CancellationToken cancellationToken)
    {
        try
        {
            using var document = JsonDocument.Parse(message);
            var root = document.RootElement;
            if (!root.TryGetProperty("type", out var type)
                || type.GetString() != "ping"
                || !root.TryGetProperty("id", out var id)
                || id.ValueKind != JsonValueKind.Number
                || !id.TryGetDouble(out var timestamp))
                return false;

            await SendJsonAsync(session, new { type = "pong", id = timestamp }, cancellationToken);
            return true;
        }
        catch (JsonException)
        {
            return false;
        }
    }

    private void ProcessMessage(string message)
    {
        try
        {
            using var document = JsonDocument.Parse(message);
            var root = document.RootElement;
            if (!root.TryGetProperty("type", out var typeElement)) return;

            switch (typeElement.GetString())
            {
                case "profile":
                    if (root.TryGetProperty("profile", out var profileElement))
                        SetProfile(profileElement.GetString());
                    break;

                case "reset":
                    _gamepad.Reset();
                    break;

                case "button":
                    if (root.TryGetProperty("control", out var controlElement)
                        && root.TryGetProperty("down", out var downElement)
                        && controlElement.ValueKind == JsonValueKind.String
                        && downElement.ValueKind is JsonValueKind.True or JsonValueKind.False)
                    {
                        var control = controlElement.GetString();
                        if (!string.IsNullOrWhiteSpace(control))
                        {
                            var isDown = downElement.GetBoolean();
                            if (control is "l2" or "r2")
                                _gamepad.SetTrigger(control, isDown ? 1d : 0d);
                            else
                                _gamepad.SetButton(control, isDown);
                        }
                    }
                    break;

                case "trigger":
                    if (root.TryGetProperty("control", out var triggerElement)
                        && root.TryGetProperty("value", out var triggerValue)
                        && triggerElement.ValueKind == JsonValueKind.String
                        && triggerValue.ValueKind == JsonValueKind.Number
                        && triggerValue.TryGetDouble(out var pressure))
                    {
                        var control = triggerElement.GetString();
                        if (!string.IsNullOrWhiteSpace(control))
                            _gamepad.SetTrigger(control, pressure);
                    }
                    break;

                case "stick":
                    if (root.TryGetProperty("stick", out var stickElement)
                        && root.TryGetProperty("x", out var xElement)
                        && root.TryGetProperty("y", out var yElement)
                        && stickElement.ValueKind == JsonValueKind.String
                        && xElement.ValueKind == JsonValueKind.Number
                        && yElement.ValueKind == JsonValueKind.Number
                        && xElement.TryGetDouble(out var x)
                        && yElement.TryGetDouble(out var y))
                    {
                        var stick = stickElement.GetString();
                        if (stick is "left" or "right")
                            _gamepad.SetStick(stick, x, y);
                    }
                    break;
            }
        }
        catch (JsonException)
        {
            // Ignore malformed packets without interrupting the controller session.
        }
    }

    private void SetProfile(string? profile)
    {
        lock (_stateLock)
        {
            _profile = profile switch
            {
                "duckstation" => "duckstation",
                "nintendo" => "nintendo",
                _ => "pc"
            };
        }
    }

    public void ReleaseAllControls() => _gamepad.Reset();

    private static string GeneratePin() =>
        RandomNumberGenerator.GetInt32(100000, 1000000).ToString();

    private static async Task<string?> ReceiveTextAsync(
        WebSocket socket, CancellationToken cancellationToken)
    {
        var buffer = new byte[4096];
        using var stream = new MemoryStream();

        while (true)
        {
            var result = await socket.ReceiveAsync(
                new ArraySegment<byte>(buffer), cancellationToken);

            if (result.MessageType == WebSocketMessageType.Close)
                return null;

            if (result.MessageType != WebSocketMessageType.Text)
                continue;

            stream.Write(buffer, 0, result.Count);
            if (stream.Length > 8192)
                throw new WebSocketException("Controller message is too large.");

            if (result.EndOfMessage)
                return Encoding.UTF8.GetString(stream.ToArray());
        }
    }

    private static async Task SendJsonAsync(
        ActiveSession session, object payload, CancellationToken cancellationToken)
    {
        await session.SendLock.WaitAsync(cancellationToken);
        try
        {
            if (session.Socket.State == WebSocketState.Open)
                await SendJsonUnsafeAsync(session.Socket, payload, cancellationToken);
        }
        finally
        {
            session.SendLock.Release();
        }
    }

    private static Task SendJsonUnsafeAsync(
        WebSocket socket, object payload, CancellationToken cancellationToken)
    {
        var bytes = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(payload));
        return socket.SendAsync(
            new ArraySegment<byte>(bytes),
            WebSocketMessageType.Text,
            true,
            cancellationToken);
    }

    public void Dispose()
    {
        _gamepad.RumbleReceived -= OnRumbleReceived;
        ActiveSession? session;
        lock (_stateLock)
        {
            session = _activeSession;
            _activeSession = null;
        }
        if (session is not null)
        {
            try { session.Cts.Cancel(); } catch { }
        }
        ReleaseAllControls();
        _gamepad.Dispose();
    }
}
