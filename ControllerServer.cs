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
        public required string ClientLabel { get; init; }
        public required string DeviceId { get; init; }
        public volatile int PlayerSlot;
        public string Profile { get; set; } = "pc";
        public long LastRumbleSentMs;
        public byte LastSentLarge;
        public byte LastSentSmall;
    }

    private readonly object _stateLock = new();
    private readonly VirtualGamepad _pad1 = new(1);
    private readonly VirtualGamepad _pad2 = new(2);
    private ActiveSession? _slot1;
    private ActiveSession? _slot2;
    private string _pin = GeneratePin();
    private volatile bool _multiPlayerEnabled = true;
    private volatile bool _rumbleForwardingEnabled = true;

    public ControllerServer()
    {
        _pad1.RumbleReceived += OnPad1RumbleReceived;
        _pad2.RumbleReceived += OnPad2RumbleReceived;
    }

    public string Pin
    {
        get { lock (_stateLock) return _pin; }
    }

    public bool MultiPlayerEnabled => _multiPlayerEnabled;
    public int MaxPlayers => _multiPlayerEnabled ? 2 : 1;

    public bool IsPlayer1Connected
    {
        get { lock (_stateLock) return _slot1 is not null; }
    }

    public bool IsPlayer2Connected
    {
        get { lock (_stateLock) return _slot2 is not null; }
    }

    public bool IsPhoneConnected
    {
        get { lock (_stateLock) return _slot1 is not null || _slot2 is not null; }
    }

    public int ConnectedCount
    {
        get
        {
            lock (_stateLock)
                return (_slot1 is not null ? 1 : 0) + (_slot2 is not null ? 1 : 0);
        }
    }

    public bool IsGamepadReady => _pad1.IsConnected && (!_multiPlayerEnabled || _pad2.IsConnected);
    public bool IsPlayerGamepadReady(int slot) => slot == 2 ? _pad2.IsConnected : _pad1.IsConnected;

    public string GamepadStatus
    {
        get
        {
            if (_multiPlayerEnabled)
            {
                if (_pad1.IsConnected && _pad2.IsConnected)
                    return "Virtual Xbox 360 #1 & #2 ready (2-Player Dual)";
                if (_pad1.IsConnected)
                    return "Virtual Xbox 360 #1 ready · Connecting #2…";
            }
            else if (_pad1.IsConnected)
            {
                return "Virtual Xbox 360 #1 ready (1-Player Single)";
            }

            return _pad1.Status;
        }
    }

    public string ConnectedClientLabel => GetClientLabel(1);

    public string GetClientLabel(int slot)
    {
        lock (_stateLock)
        {
            var session = slot == 2 ? _slot2 : _slot1;
            return session?.ClientLabel ?? string.Empty;
        }
    }

    public bool RumbleForwardingEnabled
    {
        get => _rumbleForwardingEnabled;
        set => _rumbleForwardingEnabled = value;
    }

    public double HostDeadzone
    {
        get => _pad1.HostDeadzone;
        set
        {
            _pad1.HostDeadzone = value;
            _pad2.HostDeadzone = value;
        }
    }

    public string Profile => GetProfile(1);

    public string GetProfile(int slot)
    {
        lock (_stateLock)
        {
            var session = slot == 2 ? _slot2 : _slot1;
            return session?.Profile ?? "pc";
        }
    }

    public GamepadSnapshot GetSnapshot(int slot = 1) =>
        slot == 2 ? _pad2.GetSnapshot() : _pad1.GetSnapshot();

    public void SetMultiPlayerEnabled(bool enabled)
    {
        if (_multiPlayerEnabled == enabled) return;
        _multiPlayerEnabled = enabled;

        if (enabled)
        {
            _pad2.TryConnect();
            BroadcastSlotInfo();
            return;
        }

        ActiveSession? droppedSlot2;
        lock (_stateLock)
        {
            droppedSlot2 = _slot2;
            _slot2 = null;
        }

        if (droppedSlot2 is not null)
        {
            CloseReplacedSession(droppedSlot2, "PC switched to 1-Player Single mode.");
        }
        _pad2.Disconnect("1P Single mode — Player 2 unplugged");
        BroadcastSlotInfo();
    }

    public void SwapPlayers()
    {
        ActiveSession? p1;
        ActiveSession? p2;
        lock (_stateLock)
        {
            if (!_multiPlayerEnabled) return;
            p1 = _slot1;
            p2 = _slot2;
            if (p1 is null && p2 is null) return;

            _slot1 = p2;
            _slot2 = p1;
            if (_slot1 is not null) _slot1.PlayerSlot = 1;
            if (_slot2 is not null) _slot2.PlayerSlot = 2;
        }

        _pad1.Reset();
        _pad2.Reset();
        NotifySlotAssigned(_slot1, 1);
        NotifySlotAssigned(_slot2, 2);
    }

    public string RegeneratePin()
    {
        ActiveSession? old1;
        ActiveSession? old2;
        string nextPin;
        lock (_stateLock)
        {
            nextPin = GeneratePin();
            _pin = nextPin;
            old1 = _slot1;
            old2 = _slot2;
            _slot1 = null;
            _slot2 = null;
        }

        if (old1 is not null) CloseReplacedSession(old1, "Pairing PIN regenerated.");
        if (old2 is not null) CloseReplacedSession(old2, "Pairing PIN regenerated.");
        ReleaseAllControls();
        return nextPin;
    }

    public bool TryConnectGamepad()
    {
        var p1Ok = _pad1.TryConnect();
        if (_multiPlayerEnabled)
        {
            var p2Ok = _pad2.TryConnect();
            return p1Ok && p2Ok;
        }
        return p1Ok;
    }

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

        if (!TryValidatePairMessage(hello, out var clientLabel, out var requestedSlot, out var deviceId))
        {
            await RejectPairAsync(socket, "That PIN is not correct.", "Incorrect pairing PIN.", context.RequestAborted);
            return;
        }

        using var sessionCts = CancellationTokenSource.CreateLinkedTokenSource(context.RequestAborted);
        var session = new ActiveSession
        {
            Socket = socket,
            Cts = sessionCts,
            ClientLabel = clientLabel,
            DeviceId = deviceId
        };

        var toClose = new List<ActiveSession>(2);
        var resetSlot1 = false;
        var resetSlot2 = false;
        string? rejectionMessage = null;

        lock (_stateLock)
        {
            if (requestedSlot == 2 && !_multiPlayerEnabled)
            {
                rejectionMessage = "PC host is in 1-Player mode. Switch PC to 2P Dual for two players.";
            }
            else
            {
                var assignedSlot = ResolveTargetSlotLocked(requestedSlot, deviceId, out var duplicateSlotError);
                if (duplicateSlotError is not null)
                {
                    rejectionMessage = duplicateSlotError;
                }
                else
                {
                    // Ensure this device doesn't stay registered in the other slot too.
                    if (assignedSlot == 1 && _slot2 is not null && string.Equals(_slot2.DeviceId, deviceId, StringComparison.Ordinal))
                    {
                        toClose.Add(_slot2);
                        _slot2 = null;
                        resetSlot2 = true;
                    }
                    else if (assignedSlot == 2 && _slot1 is not null && string.Equals(_slot1.DeviceId, deviceId, StringComparison.Ordinal))
                    {
                        toClose.Add(_slot1);
                        _slot1 = null;
                        resetSlot1 = true;
                    }

                    session.PlayerSlot = assignedSlot;
                    if (assignedSlot == 2)
                    {
                        if (_slot2 is not null)
                        {
                            toClose.Add(_slot2);
                            resetSlot2 = true;
                        }
                        _slot2 = session;
                    }
                    else
                    {
                        if (_slot1 is not null)
                        {
                            toClose.Add(_slot1);
                            resetSlot1 = true;
                        }
                        _slot1 = session;
                    }
                }
            }
        }

        if (rejectionMessage is not null)
        {
            await RejectPairAsync(socket, rejectionMessage, "Player slot unavailable.", context.RequestAborted);
            session.SendLock.Dispose();
            return;
        }

        if (session.PlayerSlot == 2 && !_pad2.IsConnected)
            _pad2.TryConnect();

        foreach (var replaced in toClose)
            CloseReplacedSession(replaced, "Replaced by a newer connection.");

        if (resetSlot1) _pad1.Reset();
        if (resetSlot2) _pad2.Reset();

        try
        {
            await SendJsonAsync(session, new
            {
                type = "paired",
                host = "windows",
                hostName = Environment.MachineName,
                wifiOnly = false,
                player = session.PlayerSlot,
                maxPlayers = MaxPlayers,
                p1Connected = IsPlayer1Connected,
                p2Connected = IsPlayer2Connected,
                profile = session.Profile,
                gamepadReady = IsPlayerGamepadReady(session.PlayerSlot),
                gamepadStatus = GamepadStatus,
                supportsRumble = true,
                supportsAnalog = true
            }, sessionCts.Token);

            while (socket.State == WebSocketState.Open && !sessionCts.IsCancellationRequested)
            {
                var message = await ReceiveTextAsync(socket, sessionCts.Token);
                if (message is null) break;
                if (await TryHandleControlMessageAsync(message, session, sessionCts.Token)) continue;
                ProcessInputMessage(session, message);
            }
        }
        catch (WebSocketException)
        {
            // Client closed or switched networks.
        }
        catch (OperationCanceledException)
        {
            // Session cancelled on replacement or PIN reset.
        }
        finally
        {
            var slotToReset = 0;
            lock (_stateLock)
            {
                if (ReferenceEquals(_slot1, session))
                {
                    _slot1 = null;
                    slotToReset = 1;
                }
                else if (ReferenceEquals(_slot2, session))
                {
                    _slot2 = null;
                    slotToReset = 2;
                }
            }

            if (slotToReset == 1) _pad1.Reset();
            else if (slotToReset == 2) _pad2.Reset();

            session.SendLock.Dispose();
        }
    }

    private int ResolveTargetSlotLocked(int requestedSlot, string deviceId, out string? error)
    {
        error = null;
        if (requestedSlot == 1) return 1;
        if (requestedSlot == 2) return 2;

        // Auto slot assignment: preserve reconnect slot by deviceId first.
        if (!_multiPlayerEnabled) return 1;
        if (_slot1 is not null && string.Equals(_slot1.DeviceId, deviceId, StringComparison.Ordinal))
            return 1;
        if (_slot2 is not null && string.Equals(_slot2.DeviceId, deviceId, StringComparison.Ordinal))
            return 2;
        if (_slot1 is null) return 1;
        if (_slot2 is null) return 2;

        error = "Player 1 and Player 2 slots are both active. Pick P1 or P2 specifically to take over.";
        return 1;
    }

    private async Task<bool> TryHandleControlMessageAsync(
        string message, ActiveSession session, CancellationToken cancellationToken)
    {
        try
        {
            using var document = JsonDocument.Parse(message);
            var root = document.RootElement;
            if (!root.TryGetProperty("type", out var type)) return false;

            switch (type.GetString())
            {
                case "ping":
                    if (root.TryGetProperty("id", out var id)
                        && id.ValueKind == JsonValueKind.Number
                        && id.TryGetDouble(out var timestamp))
                    {
                        await SendJsonAsync(session, new { type = "pong", id = timestamp }, cancellationToken);
                    }
                    return true;

                case "switch_player":
                    var targetSlot = root.TryGetProperty("player", out var pEl) && pEl.TryGetInt32(out var req)
                        ? req
                        : (session.PlayerSlot == 1 ? 2 : 1);
                    HandleSwitchPlayerRequest(session, targetSlot);
                    return true;

                default:
                    return false;
            }
        }
        catch (JsonException)
        {
            return false;
        }
    }

    private void HandleSwitchPlayerRequest(ActiveSession requester, int targetSlot)
    {
        if (!_multiPlayerEnabled || (targetSlot != 1 && targetSlot != 2))
        {
            NotifySlotAssigned(requester, requester.PlayerSlot);
            return;
        }

        ActiveSession? otherSession = null;
        var otherNewSlot = 0;

        lock (_stateLock)
        {
            var currentSlot = ReferenceEquals(_slot1, requester) ? 1 : (ReferenceEquals(_slot2, requester) ? 2 : 0);
            if (currentSlot == 0 || currentSlot == targetSlot)
            {
                NotifySlotAssigned(requester, requester.PlayerSlot);
                return;
            }

            if (targetSlot == 2)
            {
                otherSession = _slot2;
                _slot2 = requester;
                _slot1 = otherSession;
                requester.PlayerSlot = 2;
                if (otherSession is not null)
                {
                    otherSession.PlayerSlot = 1;
                    otherNewSlot = 1;
                }
            }
            else
            {
                otherSession = _slot1;
                _slot1 = requester;
                _slot2 = otherSession;
                requester.PlayerSlot = 1;
                if (otherSession is not null)
                {
                    otherSession.PlayerSlot = 2;
                    otherNewSlot = 2;
                }
            }
        }

        if (targetSlot == 2 && !_pad2.IsConnected)
            _pad2.TryConnect();

        _pad1.Reset();
        _pad2.Reset();
        NotifySlotAssigned(requester, requester.PlayerSlot);
        if (otherSession is not null)
            NotifySlotAssigned(otherSession, otherNewSlot);
    }

    private void NotifySlotAssigned(ActiveSession? session, int slot)
    {
        if (session is null || session.Socket.State != WebSocketState.Open) return;
        _ = Task.Run(async () =>
        {
            try
            {
                await SendJsonAsync(session, new
                {
                    type = "slot_assigned",
                    player = slot,
                    maxPlayers = MaxPlayers
                }, session.Cts.Token);
            }
            catch { }
        });
    }

    private void BroadcastSlotInfo()
    {
        ActiveSession? s1;
        ActiveSession? s2;
        lock (_stateLock)
        {
            s1 = _slot1;
            s2 = _slot2;
        }
        if (s1 is not null) NotifySlotAssigned(s1, 1);
        if (s2 is not null) NotifySlotAssigned(s2, 2);
    }

    private void OnPad1RumbleReceived(byte largeMotor, byte smallMotor) =>
        ForwardRumble(1, largeMotor, smallMotor);

    private void OnPad2RumbleReceived(byte largeMotor, byte smallMotor) =>
        ForwardRumble(2, largeMotor, smallMotor);

    private void ForwardRumble(int slot, byte largeMotor, byte smallMotor)
    {
        if (!_rumbleForwardingEnabled) return;

        ActiveSession? session;
        lock (_stateLock)
            session = slot == 2 ? _slot2 : _slot1;
        if (session is null || session.Socket.State != WebSocketState.Open) return;

        var now = Environment.TickCount64;
        var stopping = largeMotor == 0 && smallMotor == 0;
        var wasRunning = session.LastSentLarge > 0 || session.LastSentSmall > 0;
        if (!stopping && now - session.LastRumbleSentMs < 40
            && Math.Abs(largeMotor - session.LastSentLarge) < 20
            && Math.Abs(smallMotor - session.LastSentSmall) < 20)
        {
            return;
        }
        if (stopping && !wasRunning) return;

        session.LastRumbleSentMs = now;
        session.LastSentLarge = largeMotor;
        session.LastSentSmall = smallMotor;

        _ = Task.Run(async () =>
        {
            try
            {
                await SendJsonAsync(session, new
                {
                    type = "rumble",
                    player = slot,
                    large = largeMotor,
                    small = smallMotor
                }, session.Cts.Token);
            }
            catch { }
        });
    }

    private bool TryValidatePairMessage(
        string? message, out string clientLabel, out int requestedSlot, out string deviceId)
    {
        clientLabel = "Phone";
        requestedSlot = 0;
        deviceId = Guid.NewGuid().ToString("N");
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

            if (root.TryGetProperty("player", out var playerElement) && playerElement.TryGetInt32(out var slot))
            {
                requestedSlot = slot is 1 or 2 ? slot : 0;
            }

            if (root.TryGetProperty("deviceId", out var devElement) && devElement.ValueKind == JsonValueKind.String)
            {
                var rawId = devElement.GetString()?.Trim();
                if (!string.IsNullOrEmpty(rawId))
                    deviceId = rawId;
            }

            return true;
        }
        catch (JsonException)
        {
            return false;
        }
    }

    private void ProcessInputMessage(ActiveSession session, string message)
    {
        var pad = session.PlayerSlot == 2 ? _pad2 : _pad1;

        try
        {
            using var document = JsonDocument.Parse(message);
            var root = document.RootElement;
            if (!root.TryGetProperty("type", out var typeElement)) return;

            switch (typeElement.GetString())
            {
                case "profile":
                    if (root.TryGetProperty("profile", out var profileElement))
                        session.Profile = NormalizeProfile(profileElement.GetString());
                    break;

                case "reset":
                    pad.Reset();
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
                            ApplyButtonWithProfile(session, pad, control, isDown);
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
                            pad.SetTrigger(control, pressure);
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
                            pad.SetStick(stick, x, y);
                    }
                    break;
            }
        }
        catch (JsonException)
        {
            // Ignore malformed packets without interrupting the controller session.
        }
    }

    private static void ApplyButtonWithProfile(ActiveSession session, VirtualGamepad pad, string control, bool isDown)
    {
        if (isDown || !string.Equals(session.Profile, "mesen", StringComparison.Ordinal))
        {
            if (control is "l2" or "r2")
                pad.SetTrigger(control, isDown ? 1d : 0d);
            else
                pad.SetButton(control, isDown);
            return;
        }

        // In Mesen mode, ensure at least ~65ms pulse so 60Hz XInput polling never misses fast taps.
        _ = Task.Run(async () =>
        {
            await Task.Delay(65).ConfigureAwait(false);
            if (control is "l2" or "r2")
                pad.SetTrigger(control, 0d);
            else
                pad.SetButton(control, false);
        });
    }

    private static string NormalizeProfile(string? profile) => profile switch
    {
        "duckstation" => "duckstation",
        "nintendo" => "nintendo",
        "mesen" => "mesen",
        _ => "pc"
    };

    public void ReleaseAllControls()
    {
        _pad1.Reset();
        _pad2.Reset();
    }

    private static void CloseReplacedSession(ActiveSession replaced, string reason)
    {
        try { replaced.Cts.Cancel(); } catch { }
        try
        {
            if (replaced.Socket.State == WebSocketState.Open)
                _ = replaced.Socket.CloseAsync(WebSocketCloseStatus.NormalClosure, reason, CancellationToken.None);
        }
        catch { }
    }

    private static async Task RejectPairAsync(
        WebSocket socket, string message, string closeReason, CancellationToken cancellationToken)
    {
        if (socket.State != WebSocketState.Open) return;
        try
        {
            await SendJsonUnsafeAsync(socket, new { type = "error", message }, cancellationToken);
            await socket.CloseAsync(WebSocketCloseStatus.PolicyViolation, closeReason, cancellationToken);
        }
        catch { }
    }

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
        _pad1.RumbleReceived -= OnPad1RumbleReceived;
        _pad2.RumbleReceived -= OnPad2RumbleReceived;
        ActiveSession? s1;
        ActiveSession? s2;
        lock (_stateLock)
        {
            s1 = _slot1;
            s2 = _slot2;
            _slot1 = null;
            _slot2 = null;
        }
        if (s1 is not null)
        {
            try { s1.Cts.Cancel(); } catch { }
        }
        if (s2 is not null)
        {
            try { s2.Cts.Cancel(); } catch { }
        }
        ReleaseAllControls();
        _pad1.Dispose();
        _pad2.Dispose();
    }
}