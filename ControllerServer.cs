using System.Net.WebSockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Microsoft.AspNetCore.Http;

namespace DuckyPad;

internal sealed class ControllerServer : IDisposable
{
    private readonly SemaphoreSlim _clientGate = new(1, 1);
    private readonly object _stateLock = new();
    private readonly VirtualGamepad _gamepad = new();
    private string _profile = "pc";
    private volatile bool _isPhoneConnected;

    public string Pin { get; } =
        RandomNumberGenerator.GetInt32(100000, 1000000).ToString();

    public bool IsPhoneConnected => _isPhoneConnected;
    public bool IsGamepadReady => _gamepad.IsConnected;
    public string GamepadStatus => _gamepad.Status;

    public string Profile
    {
        get { lock (_stateLock) return _profile; }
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

        if (!await _clientGate.WaitAsync(0))
        {
            context.Response.StatusCode = StatusCodes.Status409Conflict;
            await context.Response.WriteAsync("Another controller is already connected.");
            return;
        }

        try
        {
            using var socket = await context.WebSockets.AcceptWebSocketAsync();
            var hello = await ReceiveTextAsync(socket, context.RequestAborted);
            if (!IsValidPairMessage(hello))
            {
                if (socket.State == WebSocketState.Open)
                {
                    await SendJsonAsync(socket, new { type = "error", message = "That PIN is not correct." }, context.RequestAborted);
                    await socket.CloseAsync(
                        WebSocketCloseStatus.PolicyViolation,
                        "Incorrect pairing PIN.",
                        context.RequestAborted);
                }
                return;
            }

            _isPhoneConnected = true;
            await SendJsonAsync(socket, new
            {
                type = "paired",
                profile = Profile,
                gamepadReady = IsGamepadReady,
                gamepadStatus = GamepadStatus
            }, context.RequestAborted);

            while (socket.State == WebSocketState.Open)
            {
                var message = await ReceiveTextAsync(socket, context.RequestAborted);
                if (message is null) break;
                if (await TryHandlePingAsync(message, socket, context.RequestAborted)) continue;
                ProcessMessage(message);
            }
        }
        catch (WebSocketException)
        {
            // The phone closed the browser or changed networks.
        }
        catch (OperationCanceledException)
        {
            // The connection was interrupted while receiving a message.
        }
        finally
        {
            ReleaseAllControls();
            _isPhoneConnected = false;
            _clientGate.Release();
        }
    }

    private bool IsValidPairMessage(string? message)
    {
        if (string.IsNullOrWhiteSpace(message)) return false;

        try
        {
            using var document = JsonDocument.Parse(message);
            var root = document.RootElement;
            return root.TryGetProperty("type", out var type)
                && type.GetString() == "pair"
                && root.TryGetProperty("pin", out var pin)
                && string.Equals(pin.GetString(), Pin, StringComparison.Ordinal);
        }
        catch (JsonException)
        {
            return false;
        }
    }

    private static async Task<bool> TryHandlePingAsync(
        string message, WebSocket socket, CancellationToken cancellationToken)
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

            await SendJsonAsync(socket, new { type = "pong", id = timestamp }, cancellationToken);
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
            _profile = profile == "duckstation" ? "duckstation" : "pc";
    }

    public void ReleaseAllControls() => _gamepad.Reset();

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

    private static Task SendJsonAsync(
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
        ReleaseAllControls();
        _gamepad.Dispose();
        _clientGate.Dispose();
    }
}
