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

    [STAThread]
    private static async Task Main()
    {
        ApplicationConfiguration.Initialize();

        var webRoot = HostForm.PrepareWebRoot();

        var controller = new ControllerServer();
        var builder = WebApplication.CreateBuilder(new WebApplicationOptions
        {
            ContentRootPath = AppContext.BaseDirectory,
            WebRootPath = webRoot
        });

        builder.Logging.ClearProviders();
        builder.WebHost.UseUrls($"http://0.0.0.0:{Port}");

        var app = builder.Build();
        app.UseDefaultFiles();
        app.UseStaticFiles();
        app.UseWebSockets();

        app.MapGet("/api/status", () => Results.Ok(new
        {
            app = "DuckyPad",
            connected = controller.IsConnected,
            profile = controller.Profile
        }));
        app.Map("/ws", async context => await controller.HandleAsync(context));

        try
        {
            await app.StartAsync();
            using var form = new HostForm(controller, Port);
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
            controller.ReleaseAllKeys();
            await app.DisposeAsync();
        }
    }
}

internal sealed class HostForm : Form
{
    private readonly ControllerServer _controller;
    private readonly Label _connectionStatus;
    private readonly TextBox _addressBox;
    private readonly System.Windows.Forms.Timer _timer;

    public HostForm(ControllerServer controller, int port)
    {
        _controller = controller;

        Text = "DuckyPad — Remote Gamepad";
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        MinimizeBox = true;
        ClientSize = new Size(680, 510);
        BackColor = Color.FromArgb(14, 20, 35);
        ForeColor = Color.FromArgb(238, 243, 255);
        Font = new Font("Segoe UI", 10F, FontStyle.Regular);

        var mascot = new Label
        {
            Text = "🦆",
            Font = new Font("Segoe UI Emoji", 38F),
            AutoSize = true,
            Location = new Point(28, 20)
        };
        Controls.Add(mascot);

        var title = new Label
        {
            Text = "DuckyPad",
            Font = new Font("Segoe UI Semibold", 25F, FontStyle.Bold),
            ForeColor = Color.FromArgb(255, 214, 83),
            AutoSize = true,
            Location = new Point(96, 31)
        };
        Controls.Add(title);

        var subtitle = MakeLabel(
            "Your phone becomes a controller. Your PC does the gaming.",
            31, 100, 620, 26, 11F, Color.FromArgb(172, 185, 210));
        Controls.Add(subtitle);

        var card = new Panel
        {
            Location = new Point(26, 145),
            Size = new Size(628, 215),
            BackColor = Color.FromArgb(25, 34, 55)
        };
        Controls.Add(card);

        card.Controls.Add(MakeLabel(
            "1   CONNECT TO THE SAME WI-FI",
            22, 18, 570, 24, 10F, Color.FromArgb(255, 214, 83)));

        card.Controls.Add(MakeLabel(
            "2   OPEN THIS ADDRESS ON YOUR PHONE",
            22, 56, 570, 24, 10F, Color.FromArgb(190, 204, 228)));

        var addresses = GetLocalAddresses()
            .Select(ip => $"http://{ip}:{port}")
            .ToArray();
        var displayAddress = addresses.Length > 0
            ? string.Join(Environment.NewLine, addresses)
            : $"http://127.0.0.1:{port}";

        _addressBox = new TextBox
        {
            Text = displayAddress,
            Location = new Point(22, 86),
            Size = new Size(440, 54),
            Multiline = true,
            ReadOnly = true,
            BorderStyle = BorderStyle.FixedSingle,
            BackColor = Color.FromArgb(14, 20, 35),
            ForeColor = Color.FromArgb(238, 243, 255),
            Font = new Font("Consolas", 10F)
        };
        card.Controls.Add(_addressBox);

        var copyButton = MakeButton("Copy address", 477, 86, 128, 34, false);
        copyButton.Click += (_, _) =>
        {
            Clipboard.SetText(_addressBox.Text);
            copyButton.Text = "Copied!";
        };
        card.Controls.Add(copyButton);

        card.Controls.Add(MakeLabel(
            "3   ENTER THIS PAIRING PIN ON THE PHONE",
            22, 151, 420, 24, 10F, Color.FromArgb(190, 204, 228)));

        var pin = new Label
        {
            Text = controller.Pin,
            Location = new Point(450, 142),
            Size = new Size(155, 42),
            TextAlign = ContentAlignment.MiddleCenter,
            Font = new Font("Consolas", 22F, FontStyle.Bold),
            ForeColor = Color.FromArgb(255, 214, 83),
            BackColor = Color.FromArgb(14, 20, 35)
        };
        card.Controls.Add(pin);

        _connectionStatus = MakeLabel(
            "●  Waiting for your phone…",
            30, 384, 600, 32, 12F, Color.FromArgb(255, 214, 83));
        Controls.Add(_connectionStatus);

        var hint = MakeLabel(
            "Keep this app running. Focus your game window before using the controller.",
            30, 419, 620, 30, 9F, Color.FromArgb(145, 160, 188));
        Controls.Add(hint);

        var openButton = MakeButton("Open controller on this PC", 30, 463, 230, 34, true);
        openButton.Click += (_, _) =>
            Process.Start(new ProcessStartInfo($"http://127.0.0.1:{port}") { UseShellExecute = true });
        Controls.Add(openButton);

        var exitButton = MakeButton("Exit DuckyPad", 520, 463, 130, 34, false);
        exitButton.Click += (_, _) => Close();
        Controls.Add(exitButton);

        _timer = new System.Windows.Forms.Timer { Interval = 400 };
        _timer.Tick += (_, _) =>
        {
            _connectionStatus.Text = _controller.IsConnected
                ? "●  Phone connected — controller is live"
                : "●  Waiting for your phone…";
            _connectionStatus.ForeColor = _controller.IsConnected
                ? Color.FromArgb(114, 230, 164)
                : Color.FromArgb(255, 214, 83);
        };
        _timer.Start();
        FormClosed += (_, _) => _timer.Stop();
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
        return button;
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
        return webRoot;
    }

    private static void ExtractEmbeddedFile(string resourceName, string destination)
    {
        using var source = Assembly.GetExecutingAssembly().GetManifestResourceStream(resourceName)
            ?? throw new InvalidOperationException($"Embedded resource {resourceName} is missing.");
        using var target = File.Create(destination);
        source.CopyTo(target);
    }

    private static IEnumerable<IPAddress> GetLocalAddresses()
    {
        return NetworkInterface.GetAllNetworkInterfaces()
            .Where(n => n.OperationalStatus == OperationalStatus.Up)
            .Where(n => n.NetworkInterfaceType is NetworkInterfaceType.Wireless80211
                or NetworkInterfaceType.Ethernet)
            .SelectMany(n => n.GetIPProperties().UnicastAddresses)
            .Select(a => a.Address)
            .Where(ip => ip.AddressFamily == AddressFamily.InterNetwork
                && !IPAddress.IsLoopback(ip)
                && !ip.ToString().StartsWith("169.254.", StringComparison.Ordinal))
            .Distinct()
            .OrderBy(ip => ip.ToString());
    }
}