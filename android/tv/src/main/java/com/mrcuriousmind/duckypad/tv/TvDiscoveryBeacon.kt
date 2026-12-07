package com.mrcuriousmind.duckypad.tv

import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread

/**
 * Wi-Fi-only UDP LAN discovery responder on port 47822.
 * Advertises Dual-Player (2P) virtual USB controller availability.
 */
class TvDiscoveryBeacon(private val servicePort: Int) {
    companion object {
        const val DISCOVERY_PORT = 47822
        private const val PROBE_PREFIX = "DUCKYPAD_DISCOVER_V1"
    }

    @Volatile
    private var running = false
    private var socket: DatagramSocket? = null

    fun start() {
        if (running) return
        running = true
        thread(isDaemon = true, name = "DuckyPadTvDiscovery") {
            try {
                val udp = DatagramSocket(DISCOVERY_PORT, InetAddress.getByName("0.0.0.0")).apply {
                    reuseAddress = true
                    broadcast = true
                }
                socket = udp
                val buffer = ByteArray(1024)
                while (running) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        udp.receive(packet)
                        val text = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                        if (!text.startsWith(PROBE_PREFIX)) continue

                        val addresses = JSONArray()
                        for (ep in TvNetworkHelper.getWifiEndpoints()) {
                            addresses.put(
                                JSONObject()
                                    .put("label", ep.label)
                                    .put("ip", ep.ip)
                                    .put("usb", false)
                            )
                        }
                        val response = JSONObject()
                            .put("app", "DuckyPad")
                            .put("version", 3)
                            .put("platform", "tv")
                            .put("name", Build.MODEL ?: "Android TV")
                            .put("port", servicePort)
                            .put("wifiOnly", true)
                            .put("maxPlayers", if (TvHostState.multiPlayerEnabled) 2 else 1)
                            .put("p1Connected", TvHostState.player1.connected)
                            .put("p2Connected", TvHostState.player2.connected)
                            .put("driverReady", TvHostState.driverReady)
                            .put("addresses", addresses)
                            .toString()
                            .toByteArray(StandardCharsets.UTF_8)

                        udp.send(DatagramPacket(response, response.size, packet.address, packet.port))
                    } catch (_: Exception) {
                        if (!running) break
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }
}
