package dev.hermeskotlin.core.settings

/** The dark style Luna starts in (`DarkStyle.key` of Moonlight: Night, with Dawn as its light side). */
const val LUNA_DEFAULT_DARK_STYLE = "moonlight"

/** The dark style and accent every install had by default before Luna's look. */
internal const val LUNA_OLD_DARK_STYLE = "graphite"
internal const val LUNA_OLD_ACCENT = "Blue"

/**
 * Luna's one-time move to its new default look: settings still on the old defaults (the graphite dark style with the
 * Blue accent) move to Moonlight and Gold; anyone who picked something else keeps it. Either way the move is recorded
 * ([AppSettings.lunaLookMigrated]), so it runs once and a later pick of graphite and Blue stays.
 */
fun lunaMigrateLook(settings: AppSettings): AppSettings {
    if (settings.lunaLookMigrated) return settings
    val onOldDefaults = settings.darkStyle == LUNA_OLD_DARK_STYLE && settings.accent == LUNA_OLD_ACCENT
    return if (onOldDefaults) {
        settings.copy(darkStyle = LUNA_DEFAULT_DARK_STYLE, accent = DEFAULT_ACCENT, lunaLookMigrated = true)
    } else {
        settings.copy(lunaLookMigrated = true)
    }
}
