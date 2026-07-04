package com.pokerlivemaster.network

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    data class LocalAddress(
        val hostAddress: String,
        val interfaceName: String
    )

    fun localIpAddress(): String? {
        return localIpAddresses().firstOrNull()?.hostAddress
    }

    fun localIpAddresses(): List<LocalAddress> {
        return NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { networkInterface ->
                networkInterface.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .filterNot { it.isLoopbackAddress }
                    .filter { it.isSiteLocalAddress }
                    .mapNotNull { address ->
                        val hostAddress = address.hostAddress ?: return@mapNotNull null
                        LocalAddress(
                            hostAddress = hostAddress,
                            interfaceName = networkInterface.name
                        )
                    }
            }
            .distinctBy { it.hostAddress }
            .sortedWith(
                compareByDescending<LocalAddress> { scoreInterface(it.interfaceName) }
                    .thenByDescending { scoreAddress(it.hostAddress) }
                    .thenBy { it.hostAddress }
            )
    }

    private fun <T> java.util.Enumeration<T>.toList(): List<T> {
        val items = mutableListOf<T>()
        while (hasMoreElements()) items += nextElement()
        return items
    }

    private fun scoreInterface(name: String): Int {
        val lower = name.lowercase()
        return when {
            lower.startsWith("ap") -> 100
            "wlan" in lower || "wifi" in lower || "swlan" in lower -> 90
            "p2p" in lower || "bridge" in lower || "rndis" in lower -> 70
            "tun" in lower || "vpn" in lower -> -80
            "rmnet" in lower || "ccmni" in lower || "cell" in lower -> -100
            else -> 10
        }
    }

    private fun scoreAddress(address: String): Int = when {
        address.startsWith("192.168.43.") -> 100
        address.startsWith("192.168.49.") -> 90
        address.startsWith("172.20.10.") -> 80
        address.startsWith("192.168.") -> 70
        address.startsWith("172.") -> 60
        address.startsWith("10.") -> 40
        else -> 0
    }
}
