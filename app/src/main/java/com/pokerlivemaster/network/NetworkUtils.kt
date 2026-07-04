package com.pokerlivemaster.network

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    fun localIpAddress(): String? {
        val addresses = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filterNot { it.isLoopbackAddress }

        return addresses.firstOrNull { it.isSiteLocalAddress }?.hostAddress
            ?: addresses.firstOrNull()?.hostAddress
    }

    private fun <T> java.util.Enumeration<T>.toList(): List<T> {
        val items = mutableListOf<T>()
        while (hasMoreElements()) items += nextElement()
        return items
    }
}
