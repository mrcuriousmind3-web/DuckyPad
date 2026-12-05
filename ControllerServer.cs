using System.Collections.Generic;
using System.Net.WebSockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Microsoft.AspNetCore.Http;

namespace DuckyPad;

internal sealed class ControllerServer
{
    private readonly SemaphoreSlim _clientGate = new(1, 1);
    private readonly object _stateLock = new();
    private readonly Dictionary<string, ushort> _pressedControls = new(StringComparer.Ordinal);
    private string _profile = "pc";
    private volatile bool _isConnected;

    public string Pin { get; } =
        RandomNumberGenerator.GetInt32(100000, 1000000).ToString();

    public bool IsConnected => _isConnected;

    public string Profile
    {
        get
        {
            lock (_stateLock) return _profile;
        }
    }

    private static readonly IReadOnlyDictionary<string, ushort> PcMap =
        new Dictionary<string, ushort>(StringComparer.Ordinal)
        {
            ["stickUp"] = 0x57, ["stickDown"] = 0x53,
            ["stickLeft"] = 0x41, ["stickRight"] = 0x44,
            ["rightStickUp"] = 0x49, ["rightStickDown"] = 0x4B,
            ["rightStickLeft"] = 0x4A, ["rightStickRight"] = 0x4C,
            ["dpadUp"] = 0x26, ["dpadDown"] = 0x28,
            ["dpadLeft"] = 0x25, ["dpadRight"] = 0x27,
            ["a"] = 0x20, ["b"] = 0x45, ["x"] = 0x51, ["y"] = 0x52,
            ["l1"] = 0xA0, ["r1"] = 0xA2,
            ["l2"] = 0x5A, ["r2"] = 0x43,
            ["start"] = 0x0D, ["select"] = 0x1B,
            ["l3"] = 0x56, ["r3"] = 0x42
        };

    // These are convenient keyboard bindings for DuckStation's controller mapper.
    // The user maps these keys once in Settings > Controllers.
    private static readonly IReadOnlyDictionary<string, ushort> DuckStationMap =
        new Dictionary<string, ushort>(StringComparer.Ordinal)
        {
            ["stickUp"] = 0x57, ["stickDown"] = 0x53,
            ["stickLeft"] = 0x41, ["stickRight"] = 0x44,
            ["rightStickUp"] = 0x54, ["rightStickDown"] = 0x47,
            ["rightStickLeft"] = 0x46, ["rightStickRight"] = 0x48,
            ["dpadUp"] = 0x26, ["dpadDown"] = 0x28,
            ["dpadLeft"] = 0x25, ["dpadRight"] = 0x27,
            ["a"] = 0x4B,       // Cross
            ["b"] = 0x4C,       // Circle
            ["x"] = 0x4A,       // Square
            ["y"] = 0x49,       // Triangle
            ["l1"] = 0x51, ["r1"] = 0x45,
            ["l2"] = 0x31, ["r2"] = 0x33,
            ["start"] = 0x0D, ["select"] = 0x08,
            ["l3"] = 0x32, ["r3"] = 0x34
        };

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
            var hello = await ReceiveTextAsync(socket, CancellationToken.None);
            if (!IsValidPairMessage(hello))
            {
                if (socket.State == WebSocketState.Open)
                {
                    await SendJsonAsync(socket, new { type = "error", message = "That PIN is not correct." });
                    await socket.CloseAsync(
                        WebSocketCloseStatus.PolicyViolation,
                        "Incorrect pairing PIN.",
                        CancellationToken.None);
                }
                return;
            }

            _isConnected = true;
            await SendJsonAsync(socket, new { type = "paired", profile = Profile });

            while (socket.State == WebSocketState.Open)
            {
                var message = await ReceiveTextAsync(socket, CancellationToken.None);
                if (message is null) break;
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
            ReleaseAllKeys();
            _isConnected = false;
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

                case "key":
                    if (!root.TryGetProperty("control", out var controlElement)
                        || !root.TryGetProperty("down", out var downElement))
                        return;

                    var control = controlElement.GetString();
                    if (string.IsNullOrWhiteSpace(control) || downElement.ValueKind is not (JsonValueKind.True or JsonValueKind.False))
                        return;

                    SetControl(control, downElement.GetBoolean());
                    break;
            }
        }
        catch (JsonException)
        {
            // Ignore malformed controller packets rather than interrupting the session.
        }
    }

    private void SetProfile(string? profile)
    {
        lock (_stateLock)
        {
            ReleaseAllKeysLocked();
            _profile = profile == "duckstation" ? "duckstation" : "pc";
        }
    }

    private void SetControl(string control, bool down)
    {
        lock (_stateLock)
        {
            if (down)
            {
                if (_pressedControls.ContainsKey(control)) return;

                var map = _profile == "duckstation" ? DuckStationMap : PcMap;
                if (map.TryGetValue(control, out var key))
                {
                    KeyboardInput.SetKey(key, true);
                    _pressedControls[control] = key;
                }
            }
            else if (_pressedControls.Remove(control, out var key))
            {
                KeyboardInput.SetKey(key, false);
            }
        }
    }

    public void ReleaseAllKeys()
    {
        lock (_stateLock) ReleaseAllKeysLocked();
    }

    private void ReleaseAllKeysLocked()
    {
        foreach (var key in _pressedControls.Values)
            KeyboardInput.SetKey(key, false);

        _pressedControls.Clear();
    }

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

    private static Task SendJsonAsync(WebSocket socket, object payload)
    {
        var bytes = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(payload));
        return socket.SendAsync(
            new ArraySegment<byte>(bytes),
            WebSocketMessageType.Text,
            true,
            CancellationToken.None);
    }
}