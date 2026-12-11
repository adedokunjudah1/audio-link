package com.freebuff.audiolink.net

import java.net.Inet4Address
import java.net.NetworkInterface

object NetUtils {

    /**
     * Finds the Wi-Fi IPv4 address of this phone. It prefers the usual
     * hotspot and home network ranges.
     */
    fun localIpv4(): String? {
        var fallback: String? = null
        try {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) continue
                for (address in nif.inetAddresses) {
                    if (address is Inet4Address && !address.isLoopbackAddress) {
                        val ip = address.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                        if (!ip.startsWith("169.254")) fallback = fallback ?: ip
                    }
                }
            }
        } catch (_: Exception) {
        }
        return fallback
    }
}
