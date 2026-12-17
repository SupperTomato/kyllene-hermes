package dev.hermeskotlin.core.gateway

import java.net.Inet4Address
import java.net.NetworkInterface

actual fun lanGatewayLinks(): List<HomeSubnet.Link> = runCatching {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .flatMap { it.interfaceAddresses.orEmpty() }
        .mapNotNull { link -> (link.address as? Inet4Address)?.let { HomeSubnet.Link(it.address, link.networkPrefixLength.toInt()) } }
}.getOrDefault(emptyList())
