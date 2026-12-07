using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Reflection;
using System.Runtime.InteropServices;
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
        using var discovery = new DiscoveryBeacon(
            Port,
            () => (controller.MaxPlayers, controller.IsPlayer1Connected, controller.IsPlayer2Connected));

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
            maxPlayers = controller.MaxPlayers,
            multiPlayer = controller.MultiPlayerEnabled,
            p1Connected = controller.IsPlayer1Connected,
            p2Connected = controller.IsPlayer2Connected,
            p1Label = controller.GetClientLabel(1),
            p2Label = controller.GetClientLabel(2),
            p1Ready = controller.IsPlayerGamepadReady(1),
            p2Ready = controller.IsPlayerGamepadReady(2),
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
    private const int WmNcLButtonDown = 0xA1;
    private const int HtCaption = 0x2;

    [DllImport("user32.dll")]
    private static extern bool ReleaseCapture();

    [DllImport("user32.dll")]
    private static extern IntPtr SendMessage(IntPtr hWnd, int msg, int wParam, int lParam);

    private readonly ControllerServer _controller;
    private readonly string _driverInstallerUrl;
    private readonly DuckMascotBadge _duckBadge;
    private readonly StatusPillBadge _p1Status;
    private readonly StatusPillBadge _p2Status;
    private readonly StatusPillBadge _deviceStatus;
    private readonly PinDisplayPill _pinLabel;
    private readonly TextBox _addressBox;
    private readonly PillButton _driverButton;
    private readonly PillButton _swapButton;
    private readonly GamepadPreviewPanel _previewPanel;
    private readonly System.Windows.Forms.Timer _statusTimer;
    private readonly System.Windows.Forms.Timer _previewTimer;
    private int _retryCounter;
    private float _animPhase;

    public HostForm(ControllerServer controller, int port, string driverInstallerUrl)
    {
        _controller = controller;
        _driverInstallerUrl = driverInstallerUrl;
        _controller.TryConnectGamepad();

        Text = "DuckyPad — Dual Remote Gamepad";
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.None;
        MaximizeBox = true;
        MinimizeBox = true;
        DoubleBuffered = true;
        SetStyle(ControlStyles.ResizeRedraw | ControlStyles.OptimizedDoubleBuffer | ControlStyles.AllPaintingInWmPaint, true);
        MinimumSize = new Size(980, 760);
        ClientSize = new Size(1020, 780);
        BackColor = Color.FromArgb(9, 13, 24);
        ForeColor = Color.FromArgb(240, 244, 255);
        Font = new Font("Segoe UI", 10F, FontStyle.Regular);

        try
        {
            Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        }
        catch { }

        HandleCreated += (_, _) => GfxHelpers.ApplyModernWindowChrome(this, 24);
        Resize += (_, _) => GfxHelpers.ApplyModernWindowChrome(this, 24);
        MouseDown += Header_MouseDown;

        _duckBadge = new DuckMascotBadge
        {
            Location = new Point(24, 18),
            Size = new Size(76, 76)
        };
        _duckBadge.MouseDown += Header_MouseDown;
        Controls.Add(_duckBadge);

        var titleLabel = new Label
        {
            Text = "DuckyPad",
            Font = new Font("Segoe UI Semibold", 23F, FontStyle.Bold),
            ForeColor = Color.FromArgb(255, 218, 92),
            BackColor = Color.Transparent,
            AutoSize = true,
            Location = new Point(106, 22)
        };
        titleLabel.MouseDown += Header_MouseDown;
        Controls.Add(titleLabel);

        var versionBadge = new StatusPillBadge
        {
            Text = "2P DUAL HOST · v2.3",
            AccentColor = Color.FromArgb(96, 206, 255),
            Location = new Point(316, 28),
            Size = new Size(182, 28),
            Font = new Font("Segoe UI Semibold", 8F, FontStyle.Bold)
        };
        versionBadge.MouseDown += Header_MouseDown;
        Controls.Add(versionBadge);

        var subtitleLabel = MakeLabel(
            "Dual Xbox 360 multi-control host · 2-Player Wi-Fi auto-discovery & USB tethering",
            108, 66, 740, 22, 9.5F, Color.FromArgb(166, 184, 214));
        subtitleLabel.MouseDown += Header_MouseDown;
        Controls.Add(subtitleLabel);

        var minButton = new PillButton
        {
            Text = "—",
            Style = PillButtonStyle.Ghost,
            CornerRadius = 14f,
            Location = new Point(920, 22),
            Size = new Size(34, 30),
            Anchor = AnchorStyles.Top | AnchorStyles.Right
        };
        minButton.Click += (_, _) => WindowState = FormWindowState.Minimized;
        Controls.Add(minButton);

        var closeButton = new PillButton
        {
            Text = "✕",
            Style = PillButtonStyle.Danger,
            CornerRadius = 14f,
            Location = new Point(962, 22),
            Size = new Size(34, 30),
            Anchor = AnchorStyles.Top | AnchorStyles.Right
        };
        closeButton.Click += (_, _) => Close();
        Controls.Add(closeButton);

        var card = new GlassCardPanel
        {
            Location = new Point(26, 108),
            Size = new Size(968, 228),
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right,
            CornerRadius = 22f
        };
        Controls.Add(card);

        card.Controls.Add(MakeLabel(
            "1   CHOOSE WI-FI OR CONNECT USB CABLE + ENABLE TETHERING (SUPPORTS 2 PHONES / BROWSERS)",
            22, 16, 920, 20, 9F, Color.FromArgb(255, 218, 92)));
        card.Controls.Add(MakeLabel(
            "2   TAP THIS PC IN BOTH MOBILE APPS (AUTO-DISCOVERED) OR USE AN ADDRESS BELOW",
            22, 42, 920, 20, 9F, Color.FromArgb(188, 204, 232)));

        var addressWell = new GlassCardPanel
        {
            Location = new Point(22, 70),
            Size = new Size(774, 66),
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right,
            CornerRadius = 14f,
            TopColor = Color.FromArgb(235, 11, 17, 31),
            BottomColor = Color.FromArgb(235, 14, 21, 37),
            BorderColor = Color.FromArgb(70, 96, 134, 198),
            HighlightColor = Color.FromArgb(22, 255, 255, 255)
        };
        card.Controls.Add(addressWell);

        _addressBox = new TextBox
        {
            Text = NetworkAddresses.BuildAddressList(port),
            Location = new Point(12, 10),
            Size = new Size(750, 44),
            Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right,
            Multiline = true,
            WordWrap = false,
            ScrollBars = ScrollBars.None,
            ReadOnly = true,
            BorderStyle = BorderStyle.None,
            BackColor = Color.FromArgb(12, 19, 34),
            ForeColor = Color.FromArgb(234, 242, 255),
            Font = new Font("Consolas", 9.8F)
        };
        addressWell.Controls.Add(_addressBox);

        var copyButton = new PillButton
        {
            Text = "Copy addresses",
            Style = PillButtonStyle.Secondary,
            CornerRadius = 14f,
            Location = new Point(808, 84),
            Size = new Size(138, 38),
            Anchor = AnchorStyles.Top | AnchorStyles.Right
        };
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
            "3   ENTER THIS SIX-DIGIT PAIRING PIN FOR PLAYER 1 & PLAYER 2 (TAP TO COPY)",
            22, 152, 540, 20, 9F, Color.FromArgb(188, 204, 232)));
        card.Controls.Add(MakeLabel(
            "USB mode = USB tethering cable (not ADB). Two players can mix Wi-Fi, USB tethering & Web Safari.",
            22, 180, 590, 20, 8.5F, Color.FromArgb(145, 164, 196)));

        var newPinButton = new PillButton
        {
            Text = "New PIN",
            Style = PillButtonStyle.Secondary,
            CornerRadius = 14f,
            Location = new Point(634, 156),
            Size = new Size(92, 42),
            Anchor = AnchorStyles.Top | AnchorStyles.Right
        };
        newPinButton.Click += (_, _) =>
        {
            _pinLabel.Text = _controller.RegeneratePin();
            _pinLabel.FlashCopied(false);
            RefreshStatus(port);
        };
        card.Controls.Add(newPinButton);

        _pinLabel = new PinDisplayPill
        {
            Text = controller.Pin,
            Location = new Point(738, 153),
            Size = new Size(208, 48),
            Anchor = AnchorStyles.Top | AnchorStyles.Right
        };
        _pinLabel.Click += (_, _) =>
        {
            try
            {
                Clipboard.SetText(_pinLabel.Text);
                _pinLabel.FlashCopied(true);
            }
            catch { }
        };
        card.Controls.Add(_pinLabel);

        _p1Status = new StatusPillBadge
        {
            Text = "P1 · Waiting…",
            AccentColor = Color.FromArgb(255, 214, 83),
            Location = new Point(26, 344),
            Size = new Size(256, 32),
            Font = new Font("Segoe UI Semibold", 9F, FontStyle.Bold),
            Anchor = AnchorStyles.Top | AnchorStyles.Left
        };
        Controls.Add(_p1Status);

        _p2Status = new StatusPillBadge
        {
            Text = "P2 · Open slot",
            AccentColor = Color.FromArgb(96, 206, 255),
            Location = new Point(290, 344),
            Size = new Size(256, 32),
            Font = new Font("Segoe UI Semibold", 9F, FontStyle.Bold),
            Anchor = AnchorStyles.Top | AnchorStyles.Left
        };
        Controls.Add(_p2Status);

        _deviceStatus = new StatusPillBadge
        {
            Text = _controller.GamepadStatus,
            AccentColor = _controller.IsGamepadReady
                ? Color.FromArgb(114, 230, 164)
                : Color.FromArgb(255, 164, 98),
            Location = new Point(26, 384),
            Size = new Size(560, 30),
            Font = new Font("Segoe UI", 9F, FontStyle.Regular),
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right
        };
        Controls.Add(_deviceStatus);

        var rumbleCheck = new ModernToggleSwitch
        {
            Text = "Forward PC rumble to phones",
            Checked = true,
            Location = new Point(660, 345),
            Size = new Size(334, 28),
            Anchor = AnchorStyles.Top | AnchorStyles.Right
        };
        rumbleCheck.CheckedChanged += (_, _) => _controller.RumbleForwardingEnabled = rumbleCheck.Checked;
        Controls.Add(rumbleCheck);

        var modeSelector = new PillSegmentSelector("1P Single", "2P Dual")
        {
            Location = new Point(588, 384),
            Size = new Size(156, 30),
            SelectedIndex = 1,
            Anchor = AnchorStyles.Top | AnchorStyles.Right
        };
        modeSelector.SelectedIndexChanged += (_, _) =>
        {
            _controller.SetMultiPlayerEnabled(modeSelector.SelectedIndex == 1);
            RefreshStatus(port);
        };
        Controls.Add(modeSelector);

        var deadzoneLabel = MakeLabel(
            "Floor:",
            754, 389, 52, 22, 9F, Color.FromArgb(164, 182, 212));
        deadzoneLabel.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        Controls.Add(deadzoneLabel);

        var deadzoneSelector = new PillSegmentSelector("Off", "2%", "5%")
        {
            Location = new Point(810, 384),
            Size = new Size(184, 30),
            SelectedIndex = 1,
            Anchor = AnchorStyles.Top | AnchorStyles.Right
        };
        deadzoneSelector.SelectedIndexChanged += (_, _) =>
        {
            _controller.HostDeadzone = deadzoneSelector.SelectedIndex switch
            {
                0 => 0.00d,
                2 => 0.05d,
                _ => 0.02d
            };
        };
        Controls.Add(deadzoneSelector);

        _previewPanel = new GamepadPreviewPanel(controller)
        {
            Location = new Point(26, 426),
            Size = new Size(968, 240),
            Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right
        };
        Controls.Add(_previewPanel);

        _driverButton = new PillButton
        {
            Text = _controller.IsGamepadReady ? "Controllers ready" : "Install / retry driver",
            Style = _controller.IsGamepadReady ? PillButtonStyle.Success : PillButtonStyle.Primary,
            CornerRadius = 15f,
            Location = new Point(26, 680),
            Size = new Size(184, 40),
            Anchor = AnchorStyles.Bottom | AnchorStyles.Left,
            Enabled = !_controller.IsGamepadReady
        };
        _driverButton.Click += (_, _) => StartDriverInstaller();
        Controls.Add(_driverButton);

        var openButton = new PillButton
        {
            Text = "Open web controller",
            Style = PillButtonStyle.Secondary,
            CornerRadius = 15f,
            Location = new Point(218, 680),
            Size = new Size(166, 40),
            Anchor = AnchorStyles.Bottom | AnchorStyles.Left
        };
        openButton.Click += (_, _) =>
            Process.Start(new ProcessStartInfo($"http://127.0.0.1:{port}") { UseShellExecute = true });
        Controls.Add(openButton);

        var testButton = new PillButton
        {
            Text = "Test gamepads",
            Style = PillButtonStyle.Secondary,
            CornerRadius = 15f,
            Location = new Point(392, 680),
            Size = new Size(128, 40),
            Anchor = AnchorStyles.Bottom | AnchorStyles.Left
        };
        testButton.Click += (_, _) =>
            Process.Start(new ProcessStartInfo("joy.cpl") { UseShellExecute = true });
        Controls.Add(testButton);

        var firewallButton = new PillButton
        {
            Text = "Allow Firewall",
            Style = PillButtonStyle.Secondary,
            CornerRadius = 15f,
            Location = new Point(528, 680),
            Size = new Size(132, 40),
            Anchor = AnchorStyles.Bottom | AnchorStyles.Left
        };
        firewallButton.Click += (_, _) => AllowFirewallRule(port);
        Controls.Add(firewallButton);

        _swapButton = new PillButton
        {
            Text = "Swap P1 ↔ P2",
            Style = PillButtonStyle.Secondary,
            CornerRadius = 15f,
            Location = new Point(668, 680),
            Size = new Size(134, 40),
            Anchor = AnchorStyles.Bottom | AnchorStyles.Left,
            Enabled = _controller.MultiPlayerEnabled
        };
        _swapButton.Click += (_, _) =>
        {
            _controller.SwapPlayers();
            RefreshStatus(port);
        };
        Controls.Add(_swapButton);

        var exitButton = new PillButton
        {
            Text = "Exit",
            Style = PillButtonStyle.Danger,
            CornerRadius = 15f,
            Location = new Point(872, 680),
            Size = new Size(122, 40),
            Anchor = AnchorStyles.Bottom | AnchorStyles.Right
        };
        exitButton.Click += (_, _) => Close();
        Controls.Add(exitButton);

        var footerHint = MakeLabel(
            "2-Player XInput ready: Player 1 (#1) + Player 2 (#2). Connect two phones or mix Phone + Web Safari. DuckStation: bind Port 1 & Port 2 to XInput.",
            28, 732, 964, 22, 8.8F, Color.FromArgb(140, 158, 190));
        footerHint.Anchor = AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
        Controls.Add(footerHint);

        _statusTimer = new System.Windows.Forms.Timer { Interval = 1000 };
        _statusTimer.Tick += (_, _) => RefreshStatus(port);
        _statusTimer.Start();

        _previewTimer = new System.Windows.Forms.Timer { Interval = 33 };
        _previewTimer.Tick += (_, _) =>
        {
            _animPhase += 0.09f;
            if (_animPhase > MathF.PI * 200f) _animPhase = 0f;

            _duckBadge.UpdateAnimation(_animPhase, _controller.IsPhoneConnected);
            _p1Status.SetPulse(_animPhase);
            _p2Status.SetPulse(_animPhase + 1.2f);

            if (_controller.IsPhoneConnected)
                _previewPanel.Invalidate();
        };
        _previewTimer.Start();
        RefreshStatus(port);

        FormClosed += (_, _) =>
        {
            _statusTimer.Stop();
            _previewTimer.Stop();
        };
    }

    protected override void OnPaintBackground(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;

        var full = new RectangleF(0, 0, Width, Height);
        using (var bg = new LinearGradientBrush(
            full,
            Color.FromArgb(8, 12, 24),
            Color.FromArgb(14, 22, 42),
            LinearGradientMode.ForwardDiagonal))
        {
            g.FillRectangle(bg, full);
        }

        // Floating anti-gravity ambient orbs
        DrawOrb(g, Width * 0.82f, 40f, 260f, Color.FromArgb(40, 74, 178, 255));
        DrawOrb(g, Width * 0.14f, Height * 0.82f, 290f, Color.FromArgb(32, 255, 200, 76));
        DrawOrb(g, Width * 0.52f, Height * 0.45f, 240f, Color.FromArgb(24, 128, 92, 255));

        if (WindowState != FormWindowState.Maximized)
        {
            using var rimPen = new Pen(Color.FromArgb(62, 120, 156, 220), 1.4f);
            GfxHelpers.DrawRoundedRect(g, rimPen, new RectangleF(0.8f, 0.8f, Width - 2.6f, Height - 2.6f), 23f);
        }
    }

    private static void DrawOrb(Graphics g, float cx, float cy, float radius, Color center)
    {
        var rect = new RectangleF(cx - radius, cy - radius, radius * 2f, radius * 2f);
        using var path = new GraphicsPath();
        path.AddEllipse(rect);
        using var pgb = new PathGradientBrush(path)
        {
            CenterColor = center,
            SurroundColors = new[] { Color.Transparent }
        };
        g.FillEllipse(pgb, rect);
    }

    private void Header_MouseDown(object? sender, MouseEventArgs e)
    {
        if (e.Button != MouseButtons.Left) return;
        ReleaseCapture();
        SendMessage(Handle, WmNcLButtonDown, HtCaption, 0);
    }

    private void RefreshStatus(int port)
    {
        var p1Live = _controller.IsPlayer1Connected;
        var p2Live = _controller.IsPlayer2Connected;
        var p1Label = _controller.GetClientLabel(1);
        var p2Label = _controller.GetClientLabel(2);

        _p1Status.Text = p1Live
            ? $"P1 · {(string.IsNullOrEmpty(p1Label) ? "Connected" : p1Label)}"
            : "P1 · Waiting…";
        _p1Status.AccentColor = p1Live
            ? Color.FromArgb(114, 230, 164)
            : Color.FromArgb(255, 214, 83);

        if (!_controller.MultiPlayerEnabled)
        {
            _p2Status.Text = "P2 · Off (1P Single)";
            _p2Status.AccentColor = Color.FromArgb(128, 146, 178);
        }
        else if (p2Live)
        {
            _p2Status.Text = $"P2 · {(string.IsNullOrEmpty(p2Label) ? "Connected" : p2Label)}";
            _p2Status.AccentColor = Color.FromArgb(96, 206, 255);
        }
        else
        {
            _p2Status.Text = "P2 · Open slot";
            _p2Status.AccentColor = Color.FromArgb(96, 206, 255);
        }

        _retryCounter++;
        if (_retryCounter % 3 == 0)
            _pinLabel.FlashCopied(false);

        if (_retryCounter % 5 == 0)
        {
            var currentAddresses = NetworkAddresses.BuildAddressList(port);
            if (!string.Equals(_addressBox.Text, currentAddresses, StringComparison.Ordinal))
                _addressBox.Text = currentAddresses;
        }
        if (!_controller.IsGamepadReady && _retryCounter % 3 == 0)
            _controller.TryConnectGamepad();

        _deviceStatus.Text = _controller.GamepadStatus;
        _deviceStatus.AccentColor = _controller.IsGamepadReady
            ? Color.FromArgb(114, 230, 164)
            : Color.FromArgb(255, 164, 98);
        _driverButton.Text = _controller.IsGamepadReady
            ? (_controller.MultiPlayerEnabled ? "Controllers ready" : "Controller ready")
            : "Install / retry driver";
        _driverButton.Style = _controller.IsGamepadReady
            ? PillButtonStyle.Success
            : PillButtonStyle.Primary;
        _driverButton.Enabled = !_controller.IsGamepadReady;
        _swapButton.Enabled = _controller.MultiPlayerEnabled && _controller.IsPhoneConnected;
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
            UseMnemonic = false,
            Location = new Point(x, y),
            Size = new Size(width, height),
            BackColor = Color.Transparent,
            ForeColor = color,
            Font = new Font("Segoe UI", size, FontStyle.Regular)
        };
}

internal sealed class GamepadPreviewPanel : Panel
{
    private readonly ControllerServer _controller;

    public GamepadPreviewPanel(ControllerServer controller)
    {
        _controller = controller;
        SetStyle(
            ControlStyles.SupportsTransparentBackColor |
            ControlStyles.OptimizedDoubleBuffer |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.UserPaint |
            ControlStyles.ResizeRedraw,
            true);
        BackColor = Color.Transparent;
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

        if (Width <= 8 || Height <= 8) return;

        var outer = new RectangleF(1f, 1f, Width - 3f, Height - 4f);
        using (var bg = new LinearGradientBrush(
            outer,
            Color.FromArgb(228, 22, 33, 56),
            Color.FromArgb(236, 13, 20, 36),
            LinearGradientMode.Vertical))
        {
            GfxHelpers.FillRoundedRect(g, bg, outer, 22f);
        }

        using (var borderPen = new Pen(Color.FromArgb(72, 116, 152, 214), 1.3f))
        {
            GfxHelpers.DrawRoundedRect(g, borderPen, outer, 22f);
        }

        if (_controller.MultiPlayerEnabled)
        {
            var padW = (outer.Width - 26f) / 2f;
            var leftRect = new RectangleF(outer.X + 8f, outer.Y + 8f, padW, outer.Height - 16f);
            var rightRect = new RectangleF(leftRect.Right + 10f, outer.Y + 8f, padW, outer.Height - 16f);

            DrawPlayerMonitor(
                g, leftRect, 1,
                _controller.GetSnapshot(1),
                _controller.IsPlayer1Connected,
                _controller.GetClientLabel(1),
                Color.FromArgb(255, 214, 83),
                compact: true);

            DrawPlayerMonitor(
                g, rightRect, 2,
                _controller.GetSnapshot(2),
                _controller.IsPlayer2Connected,
                _controller.GetClientLabel(2),
                Color.FromArgb(96, 206, 255),
                compact: true);
        }
        else
        {
            var fullRect = new RectangleF(outer.X + 8f, outer.Y + 8f, outer.Width - 16f, outer.Height - 16f);
            DrawPlayerMonitor(
                g, fullRect, 1,
                _controller.GetSnapshot(1),
                _controller.IsPlayer1Connected,
                _controller.GetClientLabel(1),
                Color.FromArgb(255, 214, 83),
                compact: false);
        }
    }

    private static void DrawPlayerMonitor(
        Graphics g,
        RectangleF bounds,
        int playerNumber,
        GamepadSnapshot snap,
        bool isConnected,
        string clientLabel,
        Color playerAccent,
        bool compact)
    {
        if (bounds.Width <= 40 || bounds.Height <= 40) return;

        var rumbleIntensity = Math.Max(snap.LargeMotor, snap.SmallMotor) / 255f;
        var rimColor = rumbleIntensity > 0.08f
            ? Color.FromArgb((int)(130 + 100 * rumbleIntensity), 255, 198, 72)
            : (isConnected
                ? Color.FromArgb(135, playerAccent)
                : Color.FromArgb(52, 108, 144, 204));

        using (var cardBg = new SolidBrush(Color.FromArgb(145, 11, 18, 32)))
        using (var cardPen = new Pen(rimColor, rumbleIntensity > 0.08f ? 1.9f : 1.2f))
        {
            GfxHelpers.FillRoundedRect(g, cardBg, bounds, 16f);
            GfxHelpers.DrawRoundedRect(g, cardPen, bounds, 16f);
        }

        // Subtle sculpted dual-grip gamepad silhouette inside this player card
        var bodyRect = new RectangleF(
            bounds.X + bounds.Width * 0.08f,
            bounds.Y + 34f,
            bounds.Width * 0.84f,
            bounds.Height - 44f);
        using (var chassisBg = new SolidBrush(Color.FromArgb(55, 18, 28, 50)))
        using (var chassisPen = new Pen(Color.FromArgb(40, playerAccent), 1.2f))
        {
            GfxHelpers.FillRoundedRect(g, chassisBg, bodyRect, compact ? 32f : 48f);
            GfxHelpers.DrawRoundedRect(g, chassisPen, bodyRect, compact ? 32f : 48f);
        }

        // Header badge + connection status + rumble pill
        var tagRect = new RectangleF(bounds.X + 10f, bounds.Y + 8f, compact ? 168f : 270f, 20f);
        using (var dotBrush = new SolidBrush(isConnected ? Color.FromArgb(114, 230, 164) : Color.FromArgb(115, 134, 168)))
        {
            g.FillEllipse(dotBrush, tagRect.X + 2f, tagRect.Y + 6f, 8f, 8f);
        }

        var titleText = isConnected
            ? $"PLAYER {playerNumber} · {(string.IsNullOrEmpty(clientLabel) ? "LIVE" : clientLabel)}"
            : $"PLAYER {playerNumber} · OPEN SLOT";
        using (var titleFont = new Font("Segoe UI Semibold", compact ? 8.0F : 8.8F, FontStyle.Bold))
        using (var titleBrush = new SolidBrush(isConnected ? playerAccent : Color.FromArgb(158, 178, 210)))
        {
            g.DrawString(titleText, titleFont, titleBrush, tagRect.X + 15f, tagRect.Y + 2f);
        }

        var rumbleText = $"RUMBLE L{snap.LargeMotor * 100 / 255}% R{snap.SmallMotor * 100 / 255}%";
        using (var rumbleFont = new Font("Segoe UI Semibold", compact ? 7.4F : 8.2F, FontStyle.Bold))
        {
            var rSize = g.MeasureString(rumbleText, rumbleFont);
            var rPill = new RectangleF(bounds.Right - rSize.Width - 20f, bounds.Y + 8f, rSize.Width + 12f, 20f);
            using var rpBg = new SolidBrush(rumbleIntensity > 0.08f ? Color.FromArgb(65, 255, 204, 82) : Color.FromArgb(155, 16, 24, 42));
            using var rpPen = new Pen(rumbleIntensity > 0.08f ? Color.FromArgb(255, 214, 83) : Color.FromArgb(65, 108, 140, 198), 1f);
            using var rpInk = new SolidBrush(rumbleIntensity > 0.08f ? Color.FromArgb(255, 224, 118) : Color.FromArgb(164, 184, 214));
            GfxHelpers.FillRoundedRect(g, rpBg, rPill, 10f);
            GfxHelpers.DrawRoundedRect(g, rpPen, rPill, 10f);
            var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
            g.DrawString(rumbleText, rumbleFont, rpInk, rPill, sf);
        }

        var centerY = bounds.Y + bounds.Height * 0.57f;
        var leftZoneX = bounds.X + bounds.Width * (compact ? 0.23f : 0.24f);
        var rightZoneX = bounds.X + bounds.Width * (compact ? 0.77f : 0.76f);

        if (compact)
        {
            var shW = Math.Clamp(bounds.Width * 0.145f, 54f, 76f);
            var shH = 20f;
            var shY = bounds.Y + 38f;
            DrawShoulderBar(g, leftZoneX - shW - 4f, shY, shW, shH, "L2", snap.L2 / 255f, playerAccent);
            DrawShoulderPill(g, leftZoneX + 4f, shY, shW, shH, "L1", snap.L1, playerAccent);
            DrawShoulderPill(g, rightZoneX - shW - 4f, shY, shW, shH, "R1", snap.R1, playerAccent);
            DrawShoulderBar(g, rightZoneX + 4f, shY, shW, shH, "R2", snap.R2 / 255f, playerAccent);

            var spread = Math.Clamp(bounds.Width * 0.095f, 34f, 48f);
            DrawStick(g, leftZoneX - spread, centerY + 8f, 27f, "L", snap.LeftX, snap.LeftY, snap.L3, playerAccent, compact: true);
            DrawDpad(g, leftZoneX + spread, centerY + 8f, 16f, 16f, snap.DpadUp, snap.DpadDown, snap.DpadLeft, snap.DpadRight, playerAccent);

            var midX = bounds.X + bounds.Width / 2f;
            DrawShoulderPill(g, midX - 24f, centerY - 6f, 48f, 20f, "SEL", snap.Select, playerAccent);
            DrawShoulderPill(g, midX - 24f, centerY + 18f, 48f, 20f, "START", snap.Start, playerAccent);

            DrawStick(g, rightZoneX - spread, centerY + 8f, 26f, "R", snap.RightX, snap.RightY, snap.R3, playerAccent, compact: true);
            DrawFaceDiamond(g, rightZoneX + spread, centerY + 8f, 18f, 10.5f, snap.A, snap.B, snap.X, snap.Y, playerAccent);
        }
        else
        {
            var shY = bounds.Y + 42f;
            DrawShoulderBar(g, leftZoneX - 96f, shY, 88f, 24f, "L2", snap.L2 / 255f, playerAccent);
            DrawShoulderPill(g, leftZoneX + 10f, shY, 88f, 24f, "L1", snap.L1, playerAccent);
            DrawShoulderPill(g, rightZoneX - 98f, shY, 88f, 24f, "R1", snap.R1, playerAccent);
            DrawShoulderBar(g, rightZoneX + 8f, shY, 88f, 24f, "R2", snap.R2 / 255f, playerAccent);

            DrawStick(g, leftZoneX - 60f, centerY + 10f, 38f, "L", snap.LeftX, snap.LeftY, snap.L3, playerAccent, compact: false);
            DrawDpad(g, leftZoneX + 60f, centerY + 10f, 22f, 21f, snap.DpadUp, snap.DpadDown, snap.DpadLeft, snap.DpadRight, playerAccent);

            var midX = bounds.X + bounds.Width / 2f;
            DrawShoulderPill(g, midX - 76f, centerY + 6f, 70f, 28f, "SELECT", snap.Select, playerAccent);
            DrawShoulderPill(g, midX + 6f, centerY + 6f, 70f, 28f, "START", snap.Start, playerAccent);

            DrawStick(g, rightZoneX - 60f, centerY + 10f, 36f, "R", snap.RightX, snap.RightY, snap.R3, playerAccent, compact: false);
            DrawFaceDiamond(g, rightZoneX + 60f, centerY + 10f, 25f, 13.5f, snap.A, snap.B, snap.X, snap.Y, playerAccent);
        }
    }

    private static void DrawShoulderBar(
        Graphics g, float x, float y, float w, float h, string label, float pressure, Color accent)
    {
        var rect = new RectangleF(x, y, w, h);
        using var bg = new SolidBrush(Color.FromArgb(205, 19, 29, 50));
        using var pen = new Pen(Color.FromArgb(88, 122, 174), 1.2f);
        GfxHelpers.FillRoundedRect(g, bg, rect, h / 2f);

        var clamped = Math.Clamp(pressure, 0f, 1f);
        if (clamped > 0.01f)
        {
            var fillRect = new RectangleF(x, y, Math.Max(14f, w * clamped), h);
            using var fill = new SolidBrush(accent);
            GfxHelpers.FillRoundedRect(g, fill, fillRect, h / 2f);
        }

        GfxHelpers.DrawRoundedRect(g, pen, rect, h / 2f);

        using var font = new Font("Segoe UI Semibold", 8.0f, FontStyle.Bold);
        using var ink = new SolidBrush(clamped > 0.55f ? Color.FromArgb(18, 24, 36) : Color.FromArgb(236, 242, 255));
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString($"{label} {(int)Math.Round(clamped * 100)}%", font, ink, rect, sf);
    }

    private static void DrawShoulderPill(
        Graphics g, float x, float y, float w, float h, string label, bool pressed, Color accent)
    {
        var rect = new RectangleF(x, y, w, h);
        using var bg = new SolidBrush(pressed ? accent : Color.FromArgb(205, 23, 35, 58));
        using var pen = new Pen(pressed ? Color.White : Color.FromArgb(88, 122, 174), 1.2f);
        GfxHelpers.FillRoundedRect(g, bg, rect, h / 2f);
        GfxHelpers.DrawRoundedRect(g, pen, rect, h / 2f);

        using var font = new Font("Segoe UI Semibold", 7.8f, FontStyle.Bold);
        using var ink = new SolidBrush(pressed ? Color.FromArgb(18, 24, 36) : Color.FromArgb(236, 242, 255));
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(label, font, ink, rect, sf);
    }

    private static void DrawStick(
        Graphics g, float cx, float cy, float r, string tag, double x, double y, bool clicked, Color accent, bool compact)
    {
        using var well = new SolidBrush(Color.FromArgb(225, 14, 22, 39));
        using var ring = new Pen(clicked ? Color.FromArgb(114, 230, 164) : Color.FromArgb(84, 114, 162), clicked ? 2.4f : 1.3f);
        g.FillEllipse(well, cx - r, cy - r, r * 2, r * 2);
        g.DrawEllipse(ring, cx - r, cy - r, r * 2, r * 2);

        using var cross = new Pen(Color.FromArgb(52, 76, 114), 1f);
        g.DrawLine(cross, cx - r * 0.72f, cy, cx + r * 0.72f, cy);
        g.DrawLine(cross, cx, cy - r * 0.72f, cx, cy + r * 0.72f);

        var kx = cx + (float)(x * r * 0.62);
        var ky = cy - (float)(y * r * 0.62);
        var kr = r * 0.37f;

        if (Math.Abs(x) > 0.05 || Math.Abs(y) > 0.05)
        {
            using var vecPen = new Pen(Color.FromArgb(150, accent), 2f) { StartCap = LineCap.Round, EndCap = LineCap.Round };
            g.DrawLine(vecPen, cx, cy, kx, ky);
            using var halo = new SolidBrush(Color.FromArgb(55, accent));
            g.FillEllipse(halo, kx - kr * 1.45f, ky - kr * 1.45f, kr * 2.9f, kr * 2.9f);
        }

        var knobRect = new RectangleF(kx - kr, ky - kr, kr * 2, kr * 2);
        using var knob = new SolidBrush(clicked ? Color.FromArgb(114, 230, 164) : accent);
        g.FillEllipse(knob, knobRect);

        using var font = new Font("Segoe UI", compact ? 7.2f : 8f, FontStyle.Bold);
        using var ink = new SolidBrush(Color.FromArgb(164, 184, 214));
        var sf = new StringFormat { Alignment = StringAlignment.Center };
        g.DrawString($"{tag} ({x:0.0},{y:0.0})", font, ink, cx, cy + r + 4, sf);
    }

    private static void DrawDpad(
        Graphics g, float cx, float cy, float step, float size, bool up, bool down, bool left, bool right, Color accent)
    {
        using var hub = new SolidBrush(Color.FromArgb(215, 22, 34, 56));
        g.FillEllipse(hub, cx - size * 0.48f, cy - size * 0.48f, size * 0.96f, size * 0.96f);
        DrawDpadCell(g, cx, cy - step, size, "▲", up, accent);
        DrawDpadCell(g, cx, cy + step, size, "▼", down, accent);
        DrawDpadCell(g, cx - step, cy, size, "◀", left, accent);
        DrawDpadCell(g, cx + step, cy, size, "▶", right, accent);
    }

    private static void DrawDpadCell(
        Graphics g, float cx, float cy, float size, string label, bool active, Color accent)
    {
        var rect = new RectangleF(cx - size / 2f, cy - size / 2f, size, size);
        using var bg = new SolidBrush(active ? accent : Color.FromArgb(215, 28, 42, 68));
        using var pen = new Pen(active ? Color.White : Color.FromArgb(76, 106, 152), 1.1f);
        GfxHelpers.FillRoundedRect(g, bg, rect, 5f);
        GfxHelpers.DrawRoundedRect(g, pen, rect, 5f);

        using var font = new Font("Segoe UI", size < 18f ? 7.2f : 8.5f, FontStyle.Bold);
        using var ink = new SolidBrush(active ? Color.FromArgb(20, 26, 38) : Color.FromArgb(228, 236, 250));
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(label, font, ink, rect, sf);
    }

    private static void DrawFaceDiamond(
        Graphics g, float cx, float cy, float offset, float r, bool a, bool b, bool x, bool y, Color accent)
    {
        _ = accent;
        DrawFaceButton(g, cx, cy - offset, r, "Y", Color.FromArgb(236, 194, 72), y);
        DrawFaceButton(g, cx - offset, cy, r, "X", Color.FromArgb(90, 164, 240), x);
        DrawFaceButton(g, cx + offset, cy, r, "B", Color.FromArgb(226, 94, 114), b);
        DrawFaceButton(g, cx, cy + offset, r, "A", Color.FromArgb(84, 206, 152), a);
    }

    private static void DrawFaceButton(Graphics g, float cx, float cy, float r, string label, Color color, bool pressed)
    {
        var rect = new RectangleF(cx - r, cy - r, r * 2, r * 2);
        if (pressed)
        {
            using var glow = new SolidBrush(Color.FromArgb(70, color));
            g.FillEllipse(glow, cx - r * 1.35f, cy - r * 1.35f, r * 2.7f, r * 2.7f);
        }

        using var fill = new SolidBrush(pressed ? color : Color.FromArgb(36, color));
        using var pen = new Pen(color, pressed ? 2.2f : 1.4f);
        g.FillEllipse(fill, rect);
        g.DrawEllipse(pen, rect);

        if (!pressed)
        {
            using var gloss = new SolidBrush(Color.FromArgb(36, 255, 255, 255));
            g.FillEllipse(gloss, cx - r * 0.55f, cy - r * 0.78f, r * 1.1f, r * 0.55f);
        }

        using var font = new Font("Segoe UI", r < 12f ? 7.8F : 9F, FontStyle.Bold);
        using var ink = new SolidBrush(pressed ? Color.FromArgb(16, 22, 34) : Color.FromArgb(236, 242, 255));
        var sf = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
        g.DrawString(label, font, ink, rect, sf);
    }
}