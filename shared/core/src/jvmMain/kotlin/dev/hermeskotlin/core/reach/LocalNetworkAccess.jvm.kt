package dev.hermeskotlin.core.reach

/** The desktop has no local network protection: every address is reached as before. */
internal actual fun reachPlatformLocalNetworkAccess(): LocalNetworkAccess = LocalNetworkAccess.Open
