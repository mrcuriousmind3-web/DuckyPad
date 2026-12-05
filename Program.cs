using System.Diagnostics;
using System.Drawing;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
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
            phoneConnected = controller.IsPhoneConnected,
            gamepadReady = controller.IsGamepadReady,
            gamepadStatus = controller.GamepadStatus,
            profile = controller.Profile
        }));
        app.Map("/ws", async context => await controller.HandleAsync(context));

        try
        {
            await app.StartAsync();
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
    private readonly TextBox _addressBox;
    private readonly Button _driverButton;
    private readonly System.Windows.Forms.Timer _timer;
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
        MinimumSize = new Size(900, 680);
        ClientSize = new Size(920, 680);
        BackColor = Color.FromArgb(12, 18, 31);
        ForeColor = Color.FromArgb(240, 244, 255);
        Font = new Font("Segoe UI", 10F, FontStyle.Regular);

        Controls.Add(new Label
        {
            Text = "🦆",
            Font = new Font("Segoe UI Emoji", 38F),
            AutoSize = true,
            Location = new Point(28, 19)
        });

        Controls.Add(new Label
        {
            Text = "DuckyPad",
            Font = new Font("Segoe UI Semibold", 25F, FontStyle.Bold),
            ForeColor = Color.FromArgb(255, 214, 83),
            AutoSize = true,
            Location = new Point(96, 30)
        });

        Controls.Add(MakeLabel(
            "Your phone becomes a real Xbox-style controller for your PC.",
            31, 98, 660, 26, 11F, Color.FromArgb(172, 185, 210)));

        var card = new Panel
        {
            Location = new Point(25, 142),
            Size = new Size(870, 224),
            Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right,
            BackColor = Color.FromArgb(24, 34, 54)
        };
        Controls.Add(card);

        card.Controls.Add(MakeLabel(
            "1   CHOOSE WI-FI OR CONNECT USB CABLE + ENABLE TETHERING",
            22, 18, 820, 24, 10F, Color.FromArgb(255, 214, 83)));
        card.Controls.Add(MakeLabel(
            "2   USE THE MATCHING PC ADDRESS IN THE ANDROID APP",
            22, 55, 820, 24, 10F, Color.FromArgb(190, 204, 228)));

        var displayAddress = BuildAddressList(port);

        _addressBox = new TextBox
        {
            Text = displayAddress,
            Location = new Point(22, 84),
            Size = new Size(650, 62),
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

        var copyButton = MakeButton("Copy addresses", 727, 84, 120, 36, false);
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
            22, 162, 400, 24, 10F, Color.FromArgb(190, 204, 228)));
        card.Controls.Add(MakeLabel(
            "USB mode = USB tethering over the cable (not ADB). Use a data-capable cable.",
            22, 190, 610, 20, 8F, Color.FromArgb(145, 160, 188)));

        card.Controls.Add(new Label
        {
            Text = controller.Pin,
            Location = new Point(650, 151),
            Size = new Size(197, 47),
            Anchor = AnchorStyles.Top | AnchorStyles.Right,
            TextAlign = ContentAlignment.MiddleCenter,
            Font = new Font("Consolas", 23F, FontStyle.Bold),
            ForeColor = Color.FromArgb(255, 214, 83),
            BackColor = Color.FromArgb(12, 18, 31)
        });

        _phoneStatus = MakeLabel(
            "●  Waiting for your phone…",
            30, 382, 840, 28, 12F, Color.FromArgb(255, 214, 83));
        _phoneStatus.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
        Controls.Add(_phoneStatus);

        _deviceStatus = MakeLabel(
            _controller.GamepadStatus,
            30, 414, 840, 28, 11F,
            _controller.IsGamepadReady ? Color.FromArgb(114, 230, 164) : Color.FromArgb(255, 181, 112));
        _deviceStatus.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
        Controls.Add(_deviceStatus);

        Controls.Add(MakeLabel(
            "The driver is bundled in this EXE. Windows asks for administrator approval once.",
            30, 444, 840, 24, 9F, Color.FromArgb(145, 160, 188)));

        _driverButton = MakeButton(
            _controller.IsGamepadReady ? "Controller ready" : "Install / retry driver",
            25, 590, 188, 38, true);
        _driverButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
        _driverButton.Enabled = !_controller.IsGamepadReady;
        _driverButton.Click += (_, _) => StartDriverInstaller();
        Controls.Add(_driverButton);

        var openButton = MakeButton("Open controller here", 225, 590, 176, 38, false);
        openButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
        openButton.Click += (_, _) =>
            Process.Start(new ProcessStartInfo($"http://127.0.0.1:{port}") { UseShellExecute = true });
        Controls.Add(openButton);

        var testButton = MakeButton("Test gamepad", 413, 590, 130, 38, false);
        testButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
        testButton.Click += (_, _) =>
            Process.Start(new ProcessStartInfo("joy.cpl") { UseShellExecute = true });
        Controls.Add(testButton);

        var exitButton = MakeButton("Exit", 755, 590, 140, 38, false);
        exitButton.Anchor = AnchorStyles.Bottom | AnchorStyles.Right;
        exitButton.Click += (_, _) => Close();
        Controls.Add(exitButton);

        var footerHint = MakeLabel(
            "DuckStation: enable XInput, choose Analog Controller (DualShock), then use Automatic Mapping.",
            28, 645, 865, 28, 9F, Color.FromArgb(145, 160, 188));
        footerHint.Anchor = AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
        Controls.Add(footerHint);

        _timer = new System.Windows.Forms.Timer { Interval = 1000 };
        _timer.Tick += (_, _) =>
        {
            _phoneStatus.Text = _controller.IsPhoneConnected
                ? "●  Phone connected — sending real controller input"
                : "●  Waiting for your phone…";
            _phoneStatus.ForeColor = _controller.IsPhoneConnected
                ? Color.FromArgb(114, 230, 164)
                : Color.FromArgb(255, 214, 83);

            _retryCounter++;
            if (_retryCounter % 5 == 0)
            {
                var currentAddresses = BuildAddressList(port);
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
        };
        _timer.Start();
        FormClosed += (_, _) => _timer.Stop();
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

    private static string BuildAddressList(int port)
    {
        var addresses = NetworkInterface.GetAllNetworkInterfaces()
            .Where(network => network.OperationalStatus == OperationalStatus.Up)
            .Where(network => network.NetworkInterfaceType is NetworkInterfaceType.Wireless80211
                or NetworkInterfaceType.Ethernet)
            .SelectMany(network => network.GetIPProperties().UnicastAddresses
                .Select(unicast => (Network: network, Address: unicast.Address)))
            .Where(entry => entry.Address.AddressFamily == AddressFamily.InterNetwork
                && !IPAddress.IsLoopback(entry.Address)
                && !entry.Address.ToString().StartsWith("169.254.", StringComparison.Ordinal))
            .Select(entry =>
            {
                var adapterName = $"{entry.Network.Name} {entry.Network.Description}";
                var isUsbTether = adapterName.Contains("RNDIS", StringComparison.OrdinalIgnoreCase)
                    || adapterName.Contains("Remote NDIS", StringComparison.OrdinalIgnoreCase)
                    || adapterName.Contains("USB tether", StringComparison.OrdinalIgnoreCase)
                    || adapterName.Contains("USB Ethernet", StringComparison.OrdinalIgnoreCase);
                var label = entry.Network.NetworkInterfaceType == NetworkInterfaceType.Wireless80211
                    ? "Wi-Fi"
                    : isUsbTether ? "USB tethering" : "Ethernet";
                return (Label: label, Address: entry.Address);
            })
            .Distinct()
            .OrderBy(entry => entry.Label == "Wi-Fi" ? 0 : entry.Label == "USB tethering" ? 1 : 2)
            .ThenBy(entry => entry.Address.ToString())
            .ToArray();

        return addresses.Length > 0
            ? string.Join(Environment.NewLine, addresses.Select(entry =>
                $"{entry.Label}: http://{entry.Address}:{port}"))
            : $"No active network address found. Start Wi-Fi or USB tethering. Local fallback: http://127.0.0.1:{port}";
    }
}
