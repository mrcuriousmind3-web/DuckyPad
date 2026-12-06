package com.mrcuriousmind.duckypad

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets

data class DiscoveredHost(
    val platform: String,
    val name: String,
    val ip: String,
    val port: Int,
    val label: String,
    val usb: Boolean,
    val wifiOnly: Boolean,
    val maxPlayers: Int = 2,
    val p1Connected: Boolean = false,
    val p2Connected: Boolean = false
)

object LanScanner {
    private const val DISCOVERY_PORT = 47822
    private const val PROBE = "DUCKYPAD_DISCOVER_V1"

    fun scan(timeoutMs: Int = 1100): List<DiscoveredHost> {
        val found = linkedMapOf<String, DiscoveredHost>()
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 250
            }
            val payload = PROBE.toByteArray(StandardCharsets.UTF_8)
            val targets = collectBroadcastAddresses()
            for (addr in targets) {
                try {
                    socket.send(DatagramPacket(payload, payload.size, addr, DISCOVERY_PORT))
                } catch (_: Exception) {
                }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                    val json = JSONObject(text)
                    if (json.optString("app") != "DuckyPad") continue

                    val platform = json.optString("platform", "windows")
                    val name = json.optString("name", platform.uppercase())
                    val port = json.optInt("port", 47821)
                    val wifiOnly = json.optBoolean("wifiOnly", platform == "tv")
                    val maxPlayers = json.optInt("maxPlayers", if (platform == "tv") 1 else 2)
                    val p1Connected = json.optBoolean("p1Connected", false)
                    val p2Connected = json.optBoolean("p2Connected", false)
                    val senderIp = packet.address?.hostAddress ?: continue
                    val arr = json.optJSONArray("addresses")

                    if (arr != null && arr.length() > 0) {
                        var addedFromReply = false
                        for (i in 0 until arr.length()) {
                            val entry = arr.optJSONObject(i) ?: continue
                            val ip = entry.optString("ip").trim()
                            if (ip.isEmpty()) continue
                            val label = entry.optString("label", "Wi-Fi")
                            val usb = entry.optBoolean("usb", false)
                            if (wifiOnly && usb) continue
                            found["$ip:$port"] = DiscoveredHost(
                                platform, name, ip, port, label, usb, wifiOnly,
                                maxPlayers, p1Connected, p2Connected
                            )
                            addedFromReply = true
                        }
                        if (!addedFromReply) {
                            found["$senderIp:$port"] = DiscoveredHost(
                                platform, name, senderIp, port, "Wi-Fi", false, wifiOnly,
                                maxPlayers, p1Connected, p2Connected
                            )
                        }
                    } else {
                        found["$senderIp:$port"] = DiscoveredHost(
                            platform, name, senderIp, port, "Wi-Fi", false, wifiOnly,
                            maxPlayers, p1Connected, p2Connected
                        )
                    }
                } catch (_: SocketTimeoutException) {
                    // Continue waiting until total scan deadline expires.
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }

        return found.values.sortedWith(
            compareBy<DiscoveredHost> { if (it.platform == "tv") 1 else 0 }
                .thenBy { if (it.usb) 1 else 0 }
                .thenBy { it.name }
                .thenBy { it.ip }
        )
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        try {
            result.add(InetAddress.getByName("255.255.255.255"))
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return result.toList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (ifAddr in iface.interfaceAddresses) {
                    val addr = ifAddr.address
                    val bcast = ifAddr.broadcast
                    if (addr is Inet4Address && bcast != null) {
                        result.add(bcast)
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result.toList()
    }
}