using Nefarius.ViGEm.Client;
using Nefarius.ViGEm.Client.Targets;
using Nefarius.ViGEm.Client.Targets.Xbox360;

namespace DuckyPad;

internal readonly record struct GamepadSnapshot(
    bool DpadUp,
    bool DpadDown,
    bool DpadLeft,
    bool DpadRight,
    bool A,
    bool B,
    bool X,
    bool Y,
    bool L1,
    bool R1,
    bool L3,
    bool R3,
    bool Select,
    bool Start,
    byte L2,
    byte R2,
    double LeftX,
    double LeftY,
    double RightX,
    double RightY,
    byte LargeMotor,
    byte SmallMotor);

/// <summary>
/// Owns the virtual Xbox 360 device presented to Windows, games, and emulators.
/// </summary>
internal sealed class VirtualGamepad : IDisposable
{
    private readonly int _playerNumber;
    private readonly object _sync = new();
    private ViGEmClient? _client;
    private IXbox360Controller? _pad;
    private string _status;
    private double _hostDeadzone = 0.02d;

    public VirtualGamepad(int playerNumber = 1)
    {
        _playerNumber = Math.Clamp(playerNumber, 1, 4);
        _status = $"Checking for virtual Xbox 360 #{_playerNumber} driver…";
    }

    private bool _dpadUp, _dpadDown, _dpadLeft, _dpadRight;
    private bool _a, _b, _x, _y, _l1, _r1, _l3, _r3, _select, _start;
    private byte _l2, _r2;
    private double _leftX, _leftY, _rightX, _rightY;
    private byte _largeMotor, _smallMotor;

    public event Action<byte, byte>? RumbleReceived;

    private static readonly IReadOnlyDictionary<string, Xbox360Button> Buttons =
        new Dictionary<string, Xbox360Button>(StringComparer.Ordinal)
        {
            ["dpadUp"] = Xbox360Button.Up,
            ["dpadDown"] = Xbox360Button.Down,
            ["dpadLeft"] = Xbox360Button.Left,
            ["dpadRight"] = Xbox360Button.Right,
            ["start"] = Xbox360Button.Start,
            ["select"] = Xbox360Button.Back,
            ["l3"] = Xbox360Button.LeftThumb,
            ["r3"] = Xbox360Button.RightThumb,
            ["l1"] = Xbox360Button.LeftShoulder,
            ["r1"] = Xbox360Button.RightShoulder,
            ["a"] = Xbox360Button.A,
            ["b"] = Xbox360Button.B,
            ["x"] = Xbox360Button.X,
            ["y"] = Xbox360Button.Y
        };

    public bool IsConnected
    {
        get { lock (_sync) return _pad is not null; }
    }

    public string Status
    {
        get { lock (_sync) return _status; }
    }

    public double HostDeadzone
    {
        get { lock (_sync) return _hostDeadzone; }
        set { lock (_sync) _hostDeadzone = Math.Clamp(value, 0d, 0.25d); }
    }

    public GamepadSnapshot GetSnapshot()
    {
        lock (_sync)
        {
            return new GamepadSnapshot(
                _dpadUp, _dpadDown, _dpadLeft, _dpadRight,
                _a, _b, _x, _y, _l1, _r1, _l3, _r3, _select, _start,
                _l2, _r2, _leftX, _leftY, _rightX, _rightY,
                _largeMotor, _smallMotor);
        }
    }

    public bool TryConnect()
    {
        lock (_sync)
        {
            if (_pad is not null) return true;

            ViGEmClient? client = null;
            IXbox360Controller? pad = null;

            try
            {
                client = new ViGEmClient();
                pad = client.CreateXbox360Controller();
                pad.AutoSubmitReport = false;
                pad.FeedbackReceived += OnPadFeedbackReceived;
                pad.Connect();
                pad.ResetReport();
                pad.SubmitReport();

                _client = client;
                _pad = pad;
                _status = $"Virtual Xbox 360 #{_playerNumber} ready";
                return true;
            }
            catch (Exception ex)
            {
                if (pad is not null)
                {
                    try { pad.FeedbackReceived -= OnPadFeedbackReceived; } catch { }
                    try { pad.Disconnect(); } catch { }
                }
                try { client?.Dispose(); } catch { }

                _status = ex is DllNotFoundException
                    ? "Gamepad client library could not be loaded. Reinstall DuckyPad."
                    : $"Virtual Xbox 360 #{_playerNumber} driver not detected. Install the driver included with DuckyPad.";
                return false;
            }
        }
    }

    private void OnPadFeedbackReceived(object? sender, Xbox360FeedbackReceivedEventArgs e)
    {
        lock (_sync)
        {
            _largeMotor = e.LargeMotor;
            _smallMotor = e.SmallMotor;
        }
        RumbleReceived?.Invoke(e.LargeMotor, e.SmallMotor);
    }

    public void SetButton(string control, bool down)
    {
        lock (_sync)
        {
            UpdateButtonSnapshot(control, down);
            if (_pad is null) return;

            try
            {
                switch (control)
                {
                    case "l2":
                        _pad.SetSliderValue(Xbox360Slider.LeftTrigger, down ? (byte)255 : (byte)0);
                        break;
                    case "r2":
                        _pad.SetSliderValue(Xbox360Slider.RightTrigger, down ? (byte)255 : (byte)0);
                        break;
                    default:
                        if (!Buttons.TryGetValue(control, out var button)) return;
                        _pad.SetButtonState(button, down);
                        break;
                }

                _pad.SubmitReport();
            }
            catch (Exception ex)
            {
                _status = "Virtual controller disconnected: " + ex.Message;
                DisconnectLocked();
            }
        }
    }

    public void SetTrigger(string control, double value)
    {
        lock (_sync)
        {
            var pressure = (byte)Math.Clamp(
                (int)Math.Round(Math.Clamp(double.IsFinite(value) ? value : 0d, 0d, 1d) * 255d), 0, 255);

            if (control == "l2") _l2 = pressure;
            else if (control == "r2") _r2 = pressure;
            else return;

            if (_pad is null) return;

            try
            {
                if (control == "l2")
                    _pad.SetSliderValue(Xbox360Slider.LeftTrigger, pressure);
                else
                    _pad.SetSliderValue(Xbox360Slider.RightTrigger, pressure);

                _pad.SubmitReport();
            }
            catch (Exception ex)
            {
                _status = "Virtual controller disconnected: " + ex.Message;
                DisconnectLocked();
            }
        }
    }

    public void SetStick(string stick, double x, double y)
    {
        lock (_sync)
        {
            x = Math.Clamp(double.IsFinite(x) ? x : 0d, -1d, 1d);
            y = Math.Clamp(double.IsFinite(y) ? y : 0d, -1d, 1d);

            if (Math.Abs(x) < _hostDeadzone) x = 0d;
            if (Math.Abs(y) < _hostDeadzone) y = 0d;

            if (stick == "left")
            {
                _leftX = x;
                _leftY = y;
            }
            else if (stick == "right")
            {
                _rightX = x;
                _rightY = y;
            }
            else
            {
                return;
            }

            if (_pad is null) return;

            static short ToAxis(double value) =>
                (short)Math.Clamp(
                    (int)Math.Round(value < 0 ? value * 32768d : value * 32767d),
                    short.MinValue,
                    short.MaxValue);

            try
            {
                if (stick == "left")
                {
                    _pad.SetAxisValue(Xbox360Axis.LeftThumbX, ToAxis(x));
                    _pad.SetAxisValue(Xbox360Axis.LeftThumbY, ToAxis(y));
                }
                else
                {
                    _pad.SetAxisValue(Xbox360Axis.RightThumbX, ToAxis(x));
                    _pad.SetAxisValue(Xbox360Axis.RightThumbY, ToAxis(y));
                }

                _pad.SubmitReport();
            }
            catch (Exception ex)
            {
                _status = "Virtual controller disconnected: " + ex.Message;
                DisconnectLocked();
            }
        }
    }

    public void Reset()
    {
        lock (_sync)
        {
            ResetSnapshotLocked();
            if (_pad is null) return;

            try
            {
                _pad.ResetReport();
                _pad.SubmitReport();
            }
            catch (Exception ex)
            {
                _status = "Virtual controller disconnected: " + ex.Message;
                DisconnectLocked();
            }
        }
    }

    private void UpdateButtonSnapshot(string control, bool down)
    {
        switch (control)
        {
            case "dpadUp": _dpadUp = down; break;
            case "dpadDown": _dpadDown = down; break;
            case "dpadLeft": _dpadLeft = down; break;
            case "dpadRight": _dpadRight = down; break;
            case "a": _a = down; break;
            case "b": _b = down; break;
            case "x": _x = down; break;
            case "y": _y = down; break;
            case "l1": _l1 = down; break;
            case "r1": _r1 = down; break;
            case "l3": _l3 = down; break;
            case "r3": _r3 = down; break;
            case "select": _select = down; break;
            case "start": _start = down; break;
            case "l2": _l2 = down ? (byte)255 : (byte)0; break;
            case "r2": _r2 = down ? (byte)255 : (byte)0; break;
        }
    }

    private void ResetSnapshotLocked()
    {
        _dpadUp = _dpadDown = _dpadLeft = _dpadRight = false;
        _a = _b = _x = _y = _l1 = _r1 = _l3 = _r3 = _select = _start = false;
        _l2 = _r2 = 0;
        _leftX = _leftY = _rightX = _rightY = 0d;
        _largeMotor = _smallMotor = 0;
    }

    public void Disconnect(string? reason = null)
    {
        lock (_sync)
        {
            ResetLocked();
            DisconnectLocked();
            _status = reason ?? $"Player {_playerNumber} controller disabled";
        }
    }

    private void DisconnectLocked()
    {
        if (_pad is not null)
        {
            try { _pad.FeedbackReceived -= OnPadFeedbackReceived; } catch { }
            try { _pad.Disconnect(); } catch { }
        }
        try { _client?.Dispose(); } catch { }
        _pad = null;
        _client = null;
    }

    public void Dispose()
    {
        lock (_sync)
        {
            ResetLocked();
            DisconnectLocked();
        }
    }

    private void ResetLocked()
    {
        ResetSnapshotLocked();
        if (_pad is null) return;
        try
        {
            _pad.ResetReport();
            _pad.SubmitReport();
        }
        catch { }
    }
}