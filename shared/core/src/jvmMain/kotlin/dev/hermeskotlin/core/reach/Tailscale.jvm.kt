package dev.hermeskotlin.core.reach

/** On the desktop Tailscale is a system service the app neither sees nor drives. */
internal actual fun reachPlatformTailscale(): ReachTailscale = ReachTailscale.None
