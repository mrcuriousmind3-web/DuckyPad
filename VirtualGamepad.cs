using Nefarius.ViGEm.Client;
using Nefarius.ViGEm.Client.Targets;
using Nefarius.ViGEm.Client.Targets.Xbox360;

namespace DuckyPad;

/// <summary>
/// Owns the virtual Xbox 360 device presented to Windows, games, and emulators.
/// </summary>
internal sealed class VirtualGamepad : IDisposable
{
    private readonly object _sync = new();
    private ViGEmClient? _client;
    private IXbox360Controller? _pad;
    private string _status = "Checking for the virtual gamepad driver…";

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
                pad.Connect();
                pad.ResetReport();
                pad.SubmitReport();

                _client = client;
                _pad = pad;
                _status = "Virtual Xbox 360 controller ready";
                return true;
            }
            catch (Exception ex)
            {
                try { pad?.Disconnect(); } catch { }
                try { client?.Dispose(); } catch { }

                _status = ex is DllNotFoundException
                    ? "Gamepad client library could not be loaded. Reinstall DuckyPad."
                    : "Virtual gamepad driver not detected. Install the driver included with DuckyPad.";
                return false;
            }
        }
    }

    public void SetButton(string control, bool down)
    {
        lock (_sync)
        {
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
            if (_pad is null) return;

            var pressure = (byte)Math.Clamp(
                (int)Math.Round(Math.Clamp(value, 0d, 1d) * 255d), 0, 255);

            try
            {
                if (control == "l2")
                    _pad.SetSliderValue(Xbox360Slider.LeftTrigger, pressure);
                else if (control == "r2")
                    _pad.SetSliderValue(Xbox360Slider.RightTrigger, pressure);
                else
                    return;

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
            if (_pad is null) return;

            x = Math.Clamp(double.IsFinite(x) ? x : 0d, -1d, 1d);
            y = Math.Clamp(double.IsFinite(y) ? y : 0d, -1d, 1d);

            // A small dead zone prevents thumb drift when a finger is lifted.
            if (Math.Abs(x) < 0.045d) x = 0d;
            if (Math.Abs(y) < 0.045d) y = 0d;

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
                else if (stick == "right")
                {
                    _pad.SetAxisValue(Xbox360Axis.RightThumbX, ToAxis(x));
                    _pad.SetAxisValue(Xbox360Axis.RightThumbY, ToAxis(y));
                }
                else
                {
                    return;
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

    private void DisconnectLocked()
    {
        try { _pad?.Disconnect(); } catch { }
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
        if (_pad is null) return;
        try
        {
            _pad.ResetReport();
            _pad.SubmitReport();
        }
        catch { }
    }
}
