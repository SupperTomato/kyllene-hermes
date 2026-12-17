package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.network.GatewayFailure

/** The things the phone-side setup doctor checks, in the order it lists them. */
enum class ReachDoctorCheck { Gateway, SignIn, LocalNetwork, Tailscale, Notifications, Battery, Microphone, PushAnywhere }

/** ✓, ✗, ? or not relevant here. */
enum class ReachDoctorMark { Ok, Problem, Unknown, NotNeeded }

/** One line of the doctor: [detail] is a value worth showing (the round trip), never an address. */
data class ReachDoctorRow(val check: ReachDoctorCheck, val mark: ReachDoctorMark, val detail: String? = null)

/**
 * What the doctor sees. A null means the platform can't tell (or there's nothing to ask on it, as on the desktop):
 * the row is then left out, or marked unknown.
 */
data class ReachDoctorInputs(
    val connection: ConnectionState,
    val roundTripMillis: Long? = null,
    /** Android 17 holds the local network back for this app; null where it doesn't. */
    val localNetworkAllowed: Boolean? = null,
    val tailnet: Boolean = false,
    val tailscaleInstalled: Boolean? = null,
    val vpnUp: Boolean? = null,
    val notificationsAllowed: Boolean? = null,
    val batteryUnrestricted: Boolean? = null,
    val microphoneAllowed: Boolean? = null,
    /** Notifications anywhere switched on, and whether its plugin is there (null: couldn't ask). */
    val pushWanted: Boolean = false,
    val pushPluginReady: Boolean? = null,
)

/** The doctor's rows for [inputs], one per check that means something on this device. */
fun reachDoctor(inputs: ReachDoctorInputs): List<ReachDoctorRow> {
    val rows = mutableListOf<ReachDoctorRow>()
    val state = inputs.connection
    rows += when (state) {
        is ConnectionState.Connected -> ReachDoctorRow(ReachDoctorCheck.Gateway, ReachDoctorMark.Ok, inputs.roundTripMillis?.let(::reachRoundTripLabel))
        is ConnectionState.Connecting -> ReachDoctorRow(ReachDoctorCheck.Gateway, ReachDoctorMark.Unknown)
        ConnectionState.Idle -> ReachDoctorRow(ReachDoctorCheck.Gateway, ReachDoctorMark.Unknown)
        else -> ReachDoctorRow(ReachDoctorCheck.Gateway, ReachDoctorMark.Problem)
    }
    rows += when (state) {
        ConnectionState.SessionExpired -> ReachDoctorRow(ReachDoctorCheck.SignIn, ReachDoctorMark.Problem)
        is ConnectionState.Connected -> ReachDoctorRow(ReachDoctorCheck.SignIn, ReachDoctorMark.Ok)
        is ConnectionState.Failed -> ReachDoctorRow(
            ReachDoctorCheck.SignIn,
            if (state.failure == GatewayFailure.SessionExpired) ReachDoctorMark.Problem else ReachDoctorMark.Unknown,
        )
        else -> ReachDoctorRow(ReachDoctorCheck.SignIn, ReachDoctorMark.Unknown)
    }
    inputs.localNetworkAllowed?.let { rows += ReachDoctorRow(ReachDoctorCheck.LocalNetwork, if (it) ReachDoctorMark.Ok else ReachDoctorMark.Problem) }
    if (inputs.tailnet && inputs.tailscaleInstalled != null) {
        val ok = inputs.tailscaleInstalled && inputs.vpnUp != false
        rows += ReachDoctorRow(ReachDoctorCheck.Tailscale, if (ok) ReachDoctorMark.Ok else ReachDoctorMark.Problem)
    }
    inputs.notificationsAllowed?.let { rows += ReachDoctorRow(ReachDoctorCheck.Notifications, if (it) ReachDoctorMark.Ok else ReachDoctorMark.Problem) }
    inputs.batteryUnrestricted?.let { rows += ReachDoctorRow(ReachDoctorCheck.Battery, if (it) ReachDoctorMark.Ok else ReachDoctorMark.Problem) }
    inputs.microphoneAllowed?.let { rows += ReachDoctorRow(ReachDoctorCheck.Microphone, if (it) ReachDoctorMark.Ok else ReachDoctorMark.Problem) }
    if (inputs.pushWanted) {
        rows += ReachDoctorRow(
            ReachDoctorCheck.PushAnywhere,
            when (inputs.pushPluginReady) {
                true -> ReachDoctorMark.Ok
                false -> ReachDoctorMark.Problem
                null -> ReachDoctorMark.Unknown
            },
        )
    }
    return rows
}

/**
 * The doctor's findings as plain text to paste into a bug report: each check and its mark, the app's [version] and
 * [platform]. No address, name or token goes in: only what was checked and how it came out.
 */
fun reachDoctorReport(rows: List<ReachDoctorRow>, version: String?, platform: String): String = buildString {
    appendLine("Kyllene setup check")
    appendLine("App: ${version ?: "unknown"} ($platform)")
    for (row in rows) {
        val mark = when (row.mark) {
            ReachDoctorMark.Ok -> "OK"
            ReachDoctorMark.Problem -> "PROBLEM"
            ReachDoctorMark.Unknown -> "?"
            ReachDoctorMark.NotNeeded -> "-"
        }
        append("- ${row.check.name}: $mark")
        row.detail?.let { append(" ($it)") }
        appendLine()
    }
}.trimEnd()

/** Which phone maker's extra background rules to name: Samsung's sleeping apps, Xiaomi's Autostart, or none. */
enum class ReachBatteryAdvice { Samsung, Xiaomi, Plain }

/** The advice for a phone by [manufacturer] and [brand] (Build.MANUFACTURER and Build.BRAND). */
fun reachBatteryAdvice(manufacturer: String, brand: String): ReachBatteryAdvice {
    val names = listOf(manufacturer, brand).map { it.lowercase() }
    return when {
        names.any { it == "samsung" } -> ReachBatteryAdvice.Samsung
        names.any { it in setOf("xiaomi", "redmi", "poco") } -> ReachBatteryAdvice.Xiaomi
        else -> ReachBatteryAdvice.Plain
    }
}
