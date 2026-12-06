using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;

namespace DuckyPad;

internal sealed record NetworkEndpointEntry(string Label, IPAddress Address)
{
    public bool IsUsbTether => Label == "USB tethering";
}

internal static class NetworkAddresses
{
    public static NetworkEndpointEntry[] GetActiveEndpoints()
    {
        return NetworkInterface.GetAllNetworkInterfaces()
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
                return new NetworkEndpointEntry(label, entry.Address);
            })
            .Distinct()
            .OrderBy(entry => entry.Label == "Wi-Fi" ? 0 : entry.Label == "USB tethering" ? 1 : 2)
            .ThenBy(entry => entry.Address.ToString(), StringComparer.Ordinal)
            .ToArray();
    }

    public static string BuildAddressList(int port)
    {
        var addresses = GetActiveEndpoints();
        return addresses.Length > 0
            ? string.Join(Environment.NewLine, addresses.Select(entry =>
                $"{entry.Label}: http://{entry.Address}:{port}"))
            : $"No active network address found. Start Wi-Fi or USB tethering. Local fallback: http://127.0.0.1:{port}";
    }
}

/// <summary>
/// Responds to UDP LAN discovery probes from the mobile app so users can tap their PC instead of typing IPs.
/// </summary>
internal sealed class DiscoveryBeacon : IDisposable
{
    public const int DiscoveryPort = 47822;
    private const string ProbePrefix = "DUCKYPAD_DISCOVER_V1";

    private readonly int _servicePort;
    private readonly Func<(int MaxPlayers, bool P1Connected, bool P2Connected)>? _statusProvider;
    private readonly CancellationTokenSource _cts = new();
    private UdpClient? _udp;
    private Task? _listenTask;

    public DiscoveryBeacon(
        int servicePort,
        Func<(int MaxPlayers, bool P1Connected, bool P2Connected)>? statusProvider = null)
    {
        _servicePort = servicePort;
        _statusProvider = statusProvider;
    }

    public void Start()
    {
        try
        {
            var client = new UdpClient(AddressFamily.InterNetwork);
            client.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            client.Client.Bind(new IPEndPoint(IPAddress.Any, DiscoveryPort));
            client.EnableBroadcast = true;
            _udp = client;
            _listenTask = Task.Run(() => ListenLoopAsync(client, _cts.Token));
        }
        catch
        {
            // Non-fatal: manual IP entry and copy/paste continue working if UDP discovery port is occupied.
        }
    }

    private async Task ListenLoopAsync(UdpClient client, CancellationToken cancellationToken)
    {
        while (!cancellationToken.IsCancellationRequested)
        {
            try
            {
                var result = await client.ReceiveAsync(cancellationToken);
                var text = Encoding.UTF8.GetString(result.Buffer);
                if (!text.StartsWith(ProbePrefix, StringComparison.Ordinal))
                    continue;

                var endpoints = NetworkAddresses.GetActiveEndpoints();
                var slotState = _statusProvider?.Invoke() ?? (MaxPlayers: 2, P1Connected: false, P2Connected: false);
                var payload = JsonSerializer.Serialize(new
                {
                    app = "DuckyPad",
                    version = 2,
                    platform = "windows",
                    name = Environment.MachineName,
                    port = _servicePort,
                    wifiOnly = false,
                    maxPlayers = slotState.MaxPlayers,
                    p1Connected = slotState.P1Connected,
                    p2Connected = slotState.P2Connected,
                    addresses = endpoints.Select(e => new
                    {
                        label = e.Label,
                        ip = e.Address.ToString(),
                        usb = e.IsUsbTether
                    })
                });
                var bytes = Encoding.UTF8.GetBytes(payload);
                await client.SendAsync(bytes, bytes.Length, result.RemoteEndPoint);
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch
            {
                // Keep responding to subsequent probes.
            }
        }
    }

    public void Dispose()
    {
        _cts.Cancel();
        try { _udp?.Dispose(); } catch { }
        _cts.Dispose();
    }
}