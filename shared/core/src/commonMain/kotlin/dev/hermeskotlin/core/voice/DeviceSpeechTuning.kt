package dev.hermeskotlin.core.voice

/**
 * How the device's own text-to-speech speaks ([DeviceSpeech]): the [engine] (an Android package; null, the device's
 * default), and its [rate] and [pitch], 1 being normal.
 */
data class DeviceSpeechTuning(val engine: String? = null, val rate: Float = 1f, val pitch: Float = 1f) {
    companion object {
        const val MIN = 0.5f
        const val MAX = 2f
        /** The steps Settings offers for rate and pitch. */
        val STEPS = listOf(0.75f, 1f, 1.25f, 1.5f)
    }
}

/** An installed text-to-speech engine: its package and the name it shows. */
data class DeviceSpeechEngine(val id: String, val label: String)

/**
 * The engines this app may use and what the device picked. [withheldDefault]: the name of the device's default engine
 * when it turns this app away (a maker's engine can serve only the maker's apps) and is left out of [engines]; empty
 * otherwise. [standIn]: the engine that reads instead when "Device default" is picked, where it's known.
 */
data class DeviceSpeechEngines(
    val engines: List<DeviceSpeechEngine> = emptyList(),
    val defaultEngine: String = "",
    val withheldDefault: String = "",
    val standIn: String = "",
)

/**
 * Which engines [offered] leaves out of the device's [default]: its name ([labelOf], null when it isn't installed at
 * all, as for one since removed) when the default is installed but not offered, and the stand-in, the first of
 * [offered] that comes with the system ([isSystem]).
 */
fun deviceSpeechEngines(
    offered: List<DeviceSpeechEngine>,
    default: String?,
    labelOf: (String) -> String?,
    isSystem: (String) -> Boolean,
): DeviceSpeechEngines {
    val withheld = default?.takeIf { it.isNotBlank() && offered.none { e -> e.id == it } }?.let(labelOf).orEmpty()
    return DeviceSpeechEngines(
        engines = offered,
        defaultEngine = default.orEmpty(),
        withheldDefault = withheld,
        standIn = if (withheld.isEmpty()) "" else offered.firstOrNull { isSystem(it.id) }?.label.orEmpty(),
    )
}

/** What Settings needs of the device's speech engines, where there are any (Android). */
interface DeviceSpeechSetup {
    fun engines(): DeviceSpeechEngines

    /** Says a short sample with [tuning]; cancelling stops it. */
    suspend fun sample(text: String, tuning: DeviceSpeechTuning): Boolean

    /** Opens the engine's own screen for installing voice data; false when there's none. */
    fun installVoiceData(engine: String?): Boolean
}
