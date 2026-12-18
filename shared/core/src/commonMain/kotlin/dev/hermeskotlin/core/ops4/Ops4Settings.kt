package dev.hermeskotlin.core.ops4

import kotlinx.serialization.Serializable

/**
 * Round 4's operations settings that follow the user from device to device ([dev.hermeskotlin.core.settings.AppSettings.ops4]).
 */
@Serializable
data class Ops4Settings(
    /** While a reply runs, a small pill counts the agent's steps (model calls) against its step budget. */
    val iterationMeter: Boolean = true,
    /** The chat shows a chip for the scheduled jobs it made, read while the chat is open. */
    val chatJobsChip: Boolean = true,
)

/**
 * One host health rule: an alert once [metric] has stayed at or over [threshold] percent for [alertMinutes], cleared
 * once it has stayed under for [clearMinutes]. Checks run every 15 minutes at most, so a few minutes is one check.
 */
@Serializable
data class Ops4HostRule(
    val on: Boolean = true,
    val threshold: Int = 90,
    val alertMinutes: Int = 15,
    val clearMinutes: Int = 15,
)

/**
 * This device's round-4 operations settings, never in a backup: health alerts about the gateways' computers and the
 * connection timing log ([dev.hermeskotlin.core.settings.AppSettings.ops4Device]). Everything is off until turned on.
 */
@Serializable
data class Ops4DeviceSettings(
    /** Checks the picked gateways' computers every 15 minutes at most and notifies when a rule trips. */
    val hostAlerts: Boolean = false,
    /** The gateways checked, by address; none checks nothing. */
    val hostAlertGateways: List<String> = emptyList(),
    val hostCpu: Ops4HostRule = Ops4HostRule(threshold = 95, alertMinutes = 30, clearMinutes = 15),
    val hostMemory: Ops4HostRule = Ops4HostRule(threshold = 90, alertMinutes = 15, clearMinutes = 15),
    val hostDisk: Ops4HostRule = Ops4HostRule(threshold = 90, alertMinutes = 0, clearMinutes = 30),
    /** An alert when a picked gateway can't be reached for [Ops4HostRule.alertMinutes]; its threshold is unused. */
    val hostUnreachable: Ops4HostRule = Ops4HostRule(threshold = 0, alertMinutes = 30, clearMinutes = 0),
    /** Records how long connecting, signing in again, opening chats and first replies take, without any content. */
    val timingLog: Boolean = false,
)
