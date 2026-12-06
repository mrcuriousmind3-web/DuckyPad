package com.mrcuriousmind.duckypad.tv

import java.net.Inet4Address
import java.net.NetworkInterface

data class TvWifiEndpoint(val label: String, val ip: String)

object TvNetworkHelper {
    /**
     * Wi-Fi / LAN only helper for Android TV.
     * Deliberately excludes USB tethering / RNDIS / cellular interfaces.
     */
    fun getWifiEndpoints(): List<TvWifiEndpoint> {
        val list = mutableListOf<TvWifiEndpoint>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = "${iface.name} ${iface.displayName}".lowercase()
                // Exclude USB tethering, RNDIS, virtual tunnels, and cellular interfaces
                if (name.contains("rndis") ||
                    name.contains("usb") ||
                    name.contains("tun") ||
                    name.contains("ppp") ||
                    name.contains("rmnet") ||
                    name.contains("ccmni") ||
                    name.contains("dummy")
                ) {
                    continue
                }
                val label = if (name.contains("wlan") || name.contains("wifi") || name.contains("wi-fi")) {
                    "Wi-Fi"
                } else {
                    "LAN / Wi-Fi"
                }
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (!ip.startsWith("169.254.")) {
                            list.add(TvWifiEndpoint(label, ip))
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return list.distinctBy { it.ip }.sortedWith(
            compareBy<TvWifiEndpoint> { if (it.label == "Wi-Fi") 0 else 1 }.thenBy { it.ip }
        )
    }

    fun buildWifiAddressSummary(port: Int): String {
        val endpoints = getWifiEndpoints()
        return if (endpoints.isEmpty()) {
            "Connect your Android TV to Wi-Fi, then reopen or wait a moment."
        } else {
            endpoints.joinToString("\n") { "${it.label}: http://${it.ip}:$port" }
        }
    }
}
