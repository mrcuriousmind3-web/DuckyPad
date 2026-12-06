using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Reflection;
using System.Windows.Forms;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Http;
using Microsoft.Extensions.Logging;

namespace DuckyPad;

internal static class Program
{
    private const int Port = 47821;
    private const string DriverInstallerUrl =
        "https://github.com/nefarius/ViGEmBus/releases/download/v1.22.0/ViGEmBus_1.22.0_x64_x86_arm64.exe";

    [STAThread]
    private static async Task Main()
    {
        ApplicationConfiguration.Initialize();

        var webRoot = HostForm.PrepareWebRoot();
        using var controller = new ControllerServer();
        using var discovery = new DiscoveryBeacon(Port);

        var builder = WebApplication.CreateBuilder(new WebApplicationOptions
        {
            ContentRootPath = AppContext.BaseDirectory,
            WebRootPath = webRoot
        });

        builder.Logging.ClearProviders();
        builder.WebHost.UseSockets(options => options.NoDelay = true);
        builder.WebHost.UseUrls($"http://0.0.0.0:{Port}");

        var app = builder.Build();
        app.UseDefaultFiles();
        app.UseStaticFiles();
        app.UseWebSockets(new WebSocketOptions
        {
            KeepAliveInterval = TimeSpan.FromSeconds(10),
            KeepAliveTimeout = TimeSpan.FromSeconds(6)
        });

        app.MapGet("/api/status", () => Results.Ok(new
        {
            app = "DuckyPad",
            host = "windows",
            hostName = Environment.MachineName,
            wifiOnly = false,
            phoneConnected = controller.IsPhoneConnected,
            clientLabel = controller.ConnectedClientLabel,
            gamepadReady = controller.IsGamepadReady,
            gamepadStatus = controller.GamepadStatus,
            profile = controller.Profile
        }));
        app.Map("/ws", async context => await controller.HandleAsync(context));

        try
        {
            await app.StartAsync();
            discovery.Start();
            using var form = new HostForm(controller, Port, DriverInstallerUrl);
            Application.Run(form);
            await app.StopAsync();
        }
        catch (Exception ex)
        {
            MessageBox.Show(
                $"DuckyPad could not start its local controller server.\n\n{ex.Message}\n\nCheck that port {Port} is not already in use.",
                "DuckyPad",
                MessageBoxButtons.OK,
                MessageBoxIcon.Error);
            try { await app.StopAsync(); } catch { /* The server may not have started. */ }
        }
        finally
        {
            controller.ReleaseAllControls();
            await app.DisposeAsync();
        }
    }
}

internal sealed class HostForm : Form
{
    private const string DriverResourceName = "DuckyPad.DriverInstaller.exe";
    private readonly ControllerServer _controller;
    private readonly string _driverInstallerUrl;
    private readonly Label _phoneStatus;
    private readonly Label _deviceStatus;
    private readonly Label _pinLabel;
    private readonly TextBox _addressBox;
    private readonly Button _driverButton;
    private readonly GamepadPreviewPanel _previewPanel;
    private readonly System.Windows.Forms.Timer _statusTimer;
    private readonly System.Windows.Forms.Timer _previewTimer;
    private int _retryCounter;

    public HostForm(ControllerServer controller, int port, string driverInstallerUrl)
    {
        _controller = controller;
        _driverInstallerUrl = driverInstallerUrl;

        Text = "DuckyPad — Remote Gamepad";
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.Sizable;
        MaximizeBox = true;
        MinimizeBox = true;
        MinimumSize = new Size(920, 710);
        ClientSize = new Size(950, 720);
        BackColor = Color.FromArgb(12, 18, 31);
        ForeColor = Color.FromArgb(240, 244, 255);
        Font = new Font("Segoe UI", 10F, FontStyle.Regular);

        try
        {
            Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        }
        catch { }

        Controls.Add(new Label
        {
            Text = "🦆",
            Font = new Font("Segoe UI Emoji", 36F),
            AutoSize = true,
            Location = new Point(26, 16)
        });

        Controls.Add(new Label
        {
            Text = "DuckyPad",
            Font = new Font("Segoe UI Semibold", 24F, FontStyle.Bold),
            ForeColor = Color.FromArgb(255, 214, 83),
            AutoSize = true,
            Location = new Point(92, 22)
        });

        Controls.Add(MakeLabel(
            "Wireless & USB-tethered virtual Xbox 360 gamepad for Windows · Auto-discovered on Wi-Fi",
            94, 68, 760, 24, 10F, Color.FromArgb(172, 185, 210)));

        var card = new Panel
        {
            Location = new Point(25, 108),
            Size = new Size(900, 224),
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right,
            BackColor = Color.FromArgb(24, 34, 54)
        };
        Controls.Add(card);

        card.Controls.Add(MakeLabel(
            "1   CHOOSE WI-FI OR CONNECT USB CABLE + ENABLE TETHERING",
            22, 16, 850, 22, 9.5F, Color.FromArgb(255, 214, 83)));
        card.Controls.Add(MakeLabel(
            "2   TAP THIS PC IN THE MOBILE APP (AUTO-DISCOVERED) OR USE AN ADDRESS BELOW",
            22, 46, 850, 22, 9.5F, Color.FromArgb(190, 204, 228)));

        _addressBox = new TextBox
        {
            Text = NetworkAddresses.BuildAddressList(port),
            Location = new Point(22, 74),
            Size = new Size(710, 62),
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right,
            Multiline = true,
            ScrollBars = ScrollBars.Vertical,
            ReadOnly = true,
            BorderStyle = BorderStyle.FixedSingle,
            BackColor = Color.FromArgb(12, 18, 31),
            ForeColor = Color.FromArgb(238, 243, 255),
            Font = new Font("Consolas", 10F)
        };
        card.Controls.Add(_addressBox);

        var copyButton = MakeButton("Copy addresses", 746, 74, 132, 36, false);
        copyButton.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        copyButton.Click += (_, _) =>
        {
            try
            {
                Clipboard.SetText(_addressBox.Text);
                copyButton.Text = "Copied!";
            }
            catch
            {
                copyButton.Text = "Copy failed";
            }
        };
        card.Controls.Add(copyButton);

        card.Controls.Add(MakeLabel(
            "3   ENTER THIS SIX-DIGIT PAIRING PIN",
            22, 152, 430, 22, 9.5F, Color.FromArgb(190, 204, 228)));
        card.Controls.Add(MakeLabel(
            "USB mode = USB tethering over the cable (not ADB). iPhone/iPad & TV apps connect over Wi-Fi.",
            22, 182, 570, 22, 8.5F, Color.FromArgb(145, 160, 188)));

        var newPinButton = MakeButton("New PIN", 582, 154, 92, 42, false);
        newPinButton.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        newPinButton.Click += (_, _) =>
        {
            _pinLabel.Text = _controller.RegeneratePin();
            _phoneStatus.Text = "●  New PIN generated — waiting for your phone…";
            _phoneStatus.ForeColor = Color.FromArgb(255, 214, 83);
        };
        card.Controls.Add(newPinButton);

        _pinLabel = new Label
        {
            Text = controller.Pin,
            Location = new Point(684, 151),
            Size = new Size(194, 47),
            Anchor = AnchorStyles.Top | AnchorStyles.Right,
            TextAlign = ContentAlignment.MiddleCenter,
            Font = new Font("Consolas", 23F, FontStyle.Bold),
            ForeColor = Color.FromArgb(255, 214, 83),
            BackColor = Color.FromArgb(12, 18, 31),
            Cursor = Cursors.Hand
        };
        _pinLabel.Click += (_, _) =>
        {
            try { Clipboard.SetText(_pinLabel.Text); } catch { }
        };
        card.Controls.Add(_pinLabel);

        _phoneStatus = MakeLabel(
            "●  Waiting for your phone…",
            28, 344, 600, 26, 11.5F, Color.FromArgb(255, 214, 83));
        _phoneStatus.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
        Controls.Add(_phoneStatus);

        _deviceStatus = MakeLabel(
            _controller.GamepadStatus,
            28, 372, 600, 24, 10F,
            _controller.IsGamepadReady ? Color.FromArgb(114, 230, 164) : Color.FromArgb(255, 181, 112));
        _deviceStatus.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
        Controls.Add(_deviceStatus);

        var rumbleCheck = new CheckBox
        {
            Text = "Forward PC rumble to phone",
            Checked = true,
            AutoSize = true,
            Location = new Point(665, 344),
            Anchor = AnchorStyles.Top | AnchorStyles.Right,
            ForeColor = Color.FromArgb(198, 211, 234),
            Font = new Font("Segoe UI", 9.5F)
        };
        rumbleCheck.CheckedChanged += (_, _) => _controller.RumbleForwardingEnabled = rumbleCheck.Checked;
        Controls.Add(rumbleCheck);

        var deadzoneLabel = MakeLabel(
            "Host floor:",
            665, 374, 76, 22, 9F, Color.FromArgb(156, 173, 201));
        deadzoneLabel.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        Controls.Add(deadzoneLabel);

        var deadzoneBox = new ComboBox
        {
            Location = new Point(744, 370),
            Size = new Size(180, 26),
            Anchor = AnchorStyles.Top | AnchorStyles.Right,
            DropDownStyle = ComboBoxStyle.DropDownList,
            BackColor = Color.FromArgb(24, 34, 54),
            ForeColor = Color.FromArgb(238, 243, 255),
            FlatStyle = FlatStyle.Flat,
            Font = new Font("Segoe UI", 9F)
        };
        deadzoneBox.Items.AddRange(new object[]
        {
            "Off (use mobile spec)",
            "Low (2%)",
            "Standard (5%)"
        });
        deadzoneBox.SelectedIndex = 1;
        deadzoneBox.SelectedIndexChanged += (_, _) =>
        {
            _controller.HostDeadzone = deadzoneBox.SelectedIndex switch
            {
                0 => 0.00d,
                2 => 0.05d,
                _ => 0.02d
            };
        };
        Controls.Add(deadzoneBox);

        _previewPanel = new GamepadPreviewPanel(controller)
        {
            Location = new Point(25, 408),
            Size = new Size(900, 198),
            Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right
        };
        Controls.Add(_previewPanel);

        _driverButton = MakeButton(
            _controller.IsGamepadReady ? "Controller ready" : "Install / retry driver",
            25, 622, 180, 38, true);
        _driverButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
        _driverButton.Enabled = !_controller.IsGamepadReady;
        _driverButton.Click += (_, _) => StartDriverInstaller();
        Controls.Add(_driverButton);

        var openButton = MakeButton("Open web controller", 215, 622, 166, 38, false);
        openButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
        openButton.Click += (_, _) =>
            Process.Start(new ProcessStartInfo($"http://127.0.0.1:{port}") { UseShellExecute = true });
        Controls.Add(openButton);

        var testButton = MakeButton("Test gamepad", 391, 622, 126, 38, false);
        testButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
        testButton.Click += (_, _) =>
            Process.Start(new ProcessStartInfo("joy.cpl") { UseShellExecute = true });
        Controls.Add(testButton);

        var firewallButton = MakeButton("Allow Firewall", 527, 622, 134, 38, false);
        firewallButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
        firewallButton.Click += (_, _) => AllowFirewallRule(port);
        Controls.Add(firewallButton);

        var exitButton = MakeButton("Exit", 795, 622, 130, 38, false);
        exitButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Right;
        exitButton.Click += (_, _) => Close();
        Controls.Add(exitButton);

        var footerHint = MakeLabel(
            "Bundled ViGEmBus driver requires one-time admin approval. DuckStation: enable XInput + Analog Controller (DualShock) + Automatic Mapping.",
            26, 672, 900, 26, 9F, Color.FromArgb(145, 160, 188));
        footerHint.Anchor = AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
        Controls.Add(footerHint);

        _statusTimer = new System.Windows.Forms.Timer { Interval = 1000 };
        _statusTimer.Tick += (_, _) => RefreshStatus(port);
        _statusTimer.Start();

        _previewTimer = new System.Windows.Forms.Timer { Interval = 33 };
        _previewTimer.Tick += (_, _) =>
        {
            if (_controller.IsPhoneConnected)
                _previewPanel.Invalidate();
        };
        _previewTimer.Start();

        FormClosed += (_, _) =>
        {
            _statusTimer.Stop();
            _previewTimer.Stop();
        };
    }

    private void RefreshStatus(int port)
    {
        _phoneStatus.Text = _controller.IsPhoneConnected
            ? $"●  {_controller.ConnectedClientLabel} connected — sending live controller input"
            : "●  Waiting for your phone…";
        _phoneStatus.ForeColor = _controller.IsPhoneConnected
            ? Color.FromArgb(114, 230, 164)
            : Color.FromArgb(255, 214, 83);

        _retryCounter++;
        if (_retryCounter % 5 == 0)
        {
            var currentAddresses = NetworkAddresses.BuildAddressList(port);
            if (!string.Equals(_addressBox.Text, currentAddresses, StringComparison.Ordinal))
                _addressBox.Text = currentAddresses;
        }
        if (!_controller.IsGamepadReady && _retryCounter % 3 == 0)
            _controller.TryConnectGamepad();

        _deviceStatus.Text = _controller.GamepadStatus;
        _deviceStatus.ForeColor = _controller.IsGamepadReady
            ? Color.FromArgb(114, 230, 164)
            : Color.FromArgb(255, 181, 112);
        _driverButton.Text = _controller.IsGamepadReady
            ? "Controller ready"
            : "Install / retry driver";
        _driverButton.Enabled = !_controller.IsGamepadReady;
        _previewPanel.Invalidate();
    }

    private void AllowFirewallRule(int port)
    {
        try
        {
            var exePath = Environment.ProcessPath;
            var args = string.IsNullOrWhiteSpace(exePath)
                ? $"advfirewall firewall add rule name=\"DuckyPad\" dir=in action=allow protocol=TCP localport={port} profile=any"
                : $"advfirewall firewall delete rule name=\"DuckyPad\" >nul 2>&1 & netsh advfirewall firewall add rule name=\"DuckyPad\" dir=in action=allow program=\"{exePath}\" enable=yes profile=any";

            Process.Start(new ProcessStartInfo("cmd.exe", $"/c netsh {args}")
            {
                UseShellExecute = true,
                Verb = "runas",
                WindowStyle = ProcessWindowStyle.Hidden
            });
            _deviceStatus.Text = "Requested Windows Firewall permission for DuckyPad on Wi-Fi & USB links.";
        }
        catch (System.ComponentModel.Win32Exception ex) when (ex.NativeErrorCode == 1223)
        {
            _deviceStatus.Text = "Windows Firewall prompt was cancelled.";
        }
        catch (Exception ex)
        {
            MessageBox.Show(
                $"Could not add the Windows Firewall rule automatically.\n\n{ex.Message}",
                "DuckyPad",
                MessageBoxButtons.OK,
                MessageBoxIcon.Warning);
        }
    }

    private void StartDriverInstaller()
    {
        try
        {
            var installerPath = ExtractDriverInstaller();
            if (installerPath is null)
            {
                Process.Start(new ProcessStartInfo(_driverInstallerUrl) { UseShellExecute = true });
                _deviceStatus.Text = "The bundled installer was unavailable. Opened the official driver release page.";
                return;
            }

            Process.Start(new ProcessStartInfo(installerPath)
            {
                UseShellExecute = true,
                Verb = "runas"
            });
            _deviceStatus.Text = "Complete the ViGEmBus setup window. DuckyPad will retry the connection automatically.";
        }
        catch (System.ComponentModel.Win32Exception ex) when (ex.NativeErrorCode == 1223)
        {
            _deviceStatus.Text = "Driver setup was cancelled. The virtual controller is not installed.";
        }
        catch (Exception ex)
        {
            MessageBox.Show(
                $"The controller driver installer could not be started.\n\n{ex.Message}",
                "DuckyPad",
                MessageBoxButtons.OK,
                MessageBoxIcon.Warning);
        }
    }

    private static string? ExtractDriverInstaller()
    {
        using var source = Assembly.GetExecutingAssembly()
            .GetManifestResourceStream(DriverResourceName);
        if (source is null) return null;

        var directory = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "DuckyPad",
            "Drivers");
        Directory.CreateDirectory(directory);

        var destination = Path.Combine(directory, "ViGEmBus-1.22.0-Setup.exe");
        using var target = File.Create(destination);
        source.CopyTo(target);
        return destination;
    }

    internal static string PrepareWebRoot()
    {
        var webRoot = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "DuckyPad",
            "wwwroot");
        Directory.CreateDirectory(webRoot);

        ExtractEmbeddedFile("DuckyPad.Web.index.html", Path.Combine(webRoot, "index.html"));
        ExtractEmbeddedFile("DuckyPad.Web.duck.svg", Path.Combine(webRoot, "duck.svg"));
        ExtractEmbeddedFile("DuckyPad.Web.app-icon.svg", Path.Combine(webRoot, "app-icon.svg"));
        ExtractEmbeddedFile("DuckyPad.Web.apple-touch-icon.png", Path.Combine(webRoot, "apple-touch-icon.png"));
        ExtractEmbeddedFile("DuckyPad.Web.site.webmanifest", Path.Combine(webRoot, "site.webmanifest"));
        return webRoot;
    }

    private static void ExtractEmbeddedFile(string resourceName, string destination)
    {
        using var source = Assembly.GetExecutingAssembly().GetManifestResourceStream(resourceName)
            ?? throw new InvalidOperationException($"Embedded resource {resourceName} is missing.");
        using var target = File.Create(destination);
        source.CopyTo(target);
    }

    private static Label MakeLabel(
        string text, int x, int y, int width, int height, float size, Color color) =>
        new()
        {
            Text = text,
            Location = new Point(x, y),
            Size = new Size(width, height),
            ForeColor = color,
            Font = new Font("Segoe UI", size, FontStyle.Regular)
        };

    private static Button MakeButton(
        string text, int x, int y, int width, int height, bool primary)
    {
        var button = new Button
        {
            Text = text,
            Location = new Point(x, y),
            Size = new Size(width, height),
            FlatStyle = FlatStyle.Flat,
            BackColor = primary
                ? Color.FromArgb(255, 214, 83)
                : Color.FromArgb(36, 48, 74),
            ForeColor = primary
                ? Color.FromArgb(26, 31, 44)
                : Color.FromArgb(238, 243, 255),
            Font = new Font("Segoe UI Semibold", 9F, FontStyle.Bold),
            Cursor = Cursors.Hand
        };
        button.FlatAppearance.BorderSize = 0;
        button.FlatAppearance.MouseOverBackColor = primary
            ? Color.FromArgb(255, 224, 121)
            : Color.FromArgb(48, 63, 94);
        return button;
    }
}

internal sealed class GamepadPreviewPanel : Panel
{
    private readonly ControllerServer _controller;

    public GamepadPreviewPanel(ControllerServer controller)
    {
        _controller = controller;
        DoubleBuffered = true;
        BackColor = Color.FromArgb(18, 28, 46);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;

        var snap = _controller.GetSnapshot();
        var w = Width;
        var h = Height;

        using var borderPen = new Pen(Color.FromArgb(44, 62, 92), 1.5f);
        g.DrawRectangle(borderPen, 0, 0, w - 1, h - 1);

        using var titleBrush = new SolidBrush(Color.FromArgb(165, 182, 212));
        using var titleFont = new Font("Segoe UI Semibold", 9F, FontStyle.Bold);
        g.DrawString("LIVE VIRTUAL CONTROLLER INPUT MONITOR", titleFont, titleBrush, 16, 12);

        var rumbleText = $"Rumble L:{snap.LargeMotor * 100 / 255}%  R:{snap.SmallMotor * 100 / 255}%";
        var rumbleSize = g.MeasureString(rumbleText, titleFont);
        g.DrawString(rumbleText, titleFont, titleBrush, w - rumbleSize.Width - 16, 12);

        var centerY = h / 2f + 10f;
        var leftZoneX = w * 0.24f;
        var rightZoneX = w * 0.76f;

        // Shoulders & Triggers
        DrawShoulderBar(g, leftZoneX - 95, 42, 85, 22, "L2", snap.L2 / 255f);
        DrawShoulderPill(g, leftZoneX + 10, 42, 85, 22, "L1", snap.L1);
        DrawShoulderPill(g, rightZoneX - 95, 42, 85, 22, "R1", snap.R1);
        DrawShoulderBar(g, rightZoneX + 10, 42, 85, 22, "R2", snap.R2 / 255f);

        // Left Stick & D-Pad
        DrawStick(g, leftZoneX - 58, centerY + 12, 36, "L", snap.LeftX, snap.LeftY, snap.L3);
        DrawDpad(g, leftZoneX + 58, centerY + 12, 22, snap.DpadUp, snap.DpadDown, snap.DpadLeft, snap.DpadRight);

        // Center Select / Start
        DrawShoulderPill(g, w / 2f - 78, centerY + 10, 68, 26, "SELECT", snap.Select);
        DrawShoulderPill(g, w / 2f + 10, centerY + 10, 68, 26, "START", snap.Start);

        // Right Stick & Face Buttons
        DrawStick(g, rightZoneX - 58, centerY + 12, 34, "R", snap.RightX, snap.RightY, snap.R3);
        DrawFaceDiamond(g, rightZoneX + 58, centerY + 12, snap.A, snap.B, snap.X, snap.Y);
    }

    private static void DrawShoulderBar(Graphics g, float x, float y, float w, float h, string label, float pressure)
    {
        using var bg = new SolidBrush(Color.FromArgb(29, 44, 70));
        using var fill = new SolidBrush(Color.FromArgb(255, 214, 83));
        using var pen = new Pen(Color.FromArgb(62, 84, 120), 1f);
        g.FillRectangle(bg, x, y, w, h);
        if (pressure > 0.01f)
            g.FillRectangle(fill, x, y, w * Math.Clamp(pressure, 0f, 1f), h);
        g.DrawRectangle(pen, x, y, w, h);

        using var font = new Font("Segoe UI Semibold", 8.5f, FontStyle.Bold);
        using var ink = new SolidBrush(pressure > 0.55f ? Color.FromArgb(20, 26, 38) : Color.FromArgb(236, 242, 255));
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString($"{label} {(int)Math.Round(pressure * 100)}%", font, ink, new RectangleF(x, y, w, h), sf);
    }

    private static void DrawShoulderPill(Graphics g, float x, float y, float w, float h, string label, bool pressed)
    {
        using var bg = new SolidBrush(pressed ? Color.FromArgb(255, 214, 83) : Color.FromArgb(29, 44, 70));
        using var pen = new Pen(pressed ? Color.FromArgb(255, 224, 130) : Color.FromArgb(62, 84, 120), 1f);
        g.FillRectangle(bg, x, y, w, h);
        g.DrawRectangle(pen, x, y, w, h);

        using var font = new Font("Segoe UI Semibold", 8.5f, FontStyle.Bold);
        using var ink = new SolidBrush(pressed ? Color.FromArgb(20, 26, 38) : Color.FromArgb(236, 242, 255));
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(label, font, ink, new RectangleF(x, y, w, h), sf);
    }

    private static void DrawStick(Graphics g, float cx, float cy, float r, string tag, double x, double y, bool clicked)
    {
        using var well = new SolidBrush(Color.FromArgb(26, 41, 66));
        using var ring = new Pen(clicked ? Color.FromArgb(114, 230, 164) : Color.FromArgb(72, 95, 132), clicked ? 2.5f : 1.3f);
        g.FillEllipse(well, cx - r, cy - r, r * 2, r * 2);
        g.DrawEllipse(ring, cx - r, cy - r, r * 2, r * 2);

        using var cross = new Pen(Color.FromArgb(52, 72, 104), 1f);
        g.DrawLine(cross, cx - r * 0.7f, cy, cx + r * 0.7f, cy);
        g.DrawLine(cross, cx, cy - r * 0.7f, cx, cy + r * 0.7f);

        var kx = cx + (float)(x * r * 0.62);
        var ky = cy - (float)(y * r * 0.62);
        var kr = r * 0.36f;
        using var knob = new SolidBrush(clicked ? Color.FromArgb(114, 230, 164) : Color.FromArgb(255, 214, 83));
        g.FillEllipse(knob, kx - kr, ky - kr, kr * 2, kr * 2);

        using var font = new Font("Segoe UI", 8f, FontStyle.Bold);
        using var ink = new SolidBrush(Color.FromArgb(156, 173, 201));
        var sf = new StringFormat { Alignment = StringAlignment.Center };
        g.DrawString($"{tag} ({x:0.00}, {y:0.00})", font, ink, cx, cy + r + 6, sf);
    }

    private static void DrawDpad(Graphics g, float cx, float cy, float step, bool up, bool down, bool left, bool right)
    {
        DrawDpadCell(g, cx, cy - step, 20, "▲", up);
        DrawDpadCell(g, cx, cy + step, 20, "▼", down);
        DrawDpadCell(g, cx - step, cy, 20, "◀", left);
        DrawDpadCell(g, cx + step, cy, 20, "▶", right);
    }

    private static void DrawDpadCell(Graphics g, float cx, float cy, float size, string label, bool active)
    {
        var rect = new RectangleF(cx - size / 2f, cy - size / 2f, size, size);
        using var bg = new SolidBrush(active ? Color.FromArgb(255, 214, 83) : Color.FromArgb(30, 47, 74));
        using var pen = new Pen(Color.FromArgb(65, 88, 124), 1f);
        g.FillRectangle(bg, rect);
        g.DrawRectangle(pen, rect.X, rect.Y, rect.Width, rect.Height);
        using var font = new Font("Segoe UI", 8.5f, FontStyle.Bold);
        using var ink = new SolidBrush(active ? Color.FromArgb(20, 26, 38) : Color.FromArgb(228, 236, 250));
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(label, font, ink, rect, sf);
    }

    private static void DrawFaceDiamond(Graphics g, float cx, float cy, bool a, bool b, bool x, bool y)
    {
        const float offset = 24f;
        const float r = 13f;
        DrawFaceButton(g, cx, cy - offset, r, "Y", Color.FromArgb(230, 189, 72), y);
        DrawFaceButton(g, cx - offset, cy, r, "X", Color.FromArgb(90, 150, 224), x);
        DrawFaceButton(g, cx + offset, cy, r, "B", Color.FromArgb(214, 92, 108), b);
        DrawFaceButton(g, cx, cy + offset, r, "A", Color.FromArgb(84, 190, 145), a);
    }

    private static void DrawFaceButton(Graphics g, float cx, float cy, float r, string label, Color color, bool pressed)
    {
        var rect = new RectangleF(cx - r, cy - r, r * 2, r * 2);
        using var fill = new SolidBrush(pressed ? color : Color.FromArgb(32, color));
        using var pen = new Pen(color, pressed ? 2f : 1.3f);
        g.FillEllipse(fill, rect);
        g.DrawEllipse(pen, rect);
        using var font = new Font("Segoe UI", 9F, FontStyle.Bold);
        using var ink = new SolidBrush(pressed ? Color.FromArgb(16, 22, 34) : Color.FromArgb(236, 242, 255));
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(label, font, ink, rect, sf);
    }
}
