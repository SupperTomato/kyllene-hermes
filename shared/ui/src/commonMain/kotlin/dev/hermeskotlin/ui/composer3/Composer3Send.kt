package dev.hermeskotlin.ui.composer3

import dev.hermeskotlin.core.composer3.Composer3Mode
import dev.hermeskotlin.core.composer3.Composer3Outgoing
import dev.hermeskotlin.core.composer3.composer3ChatKey
import dev.hermeskotlin.core.composer3.composer3Outgoing
import dev.hermeskotlin.core.composer3.composer3RankByUse
import dev.hermeskotlin.core.composer3.modeFor
import dev.hermeskotlin.core.composer3.slashUseCount
import dev.hermeskotlin.core.composer3.triggered
import dev.hermeskotlin.core.composer3.withSlashUse
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.slash.SlashKind
import dev.hermeskotlin.core.slash.SlashSuggestion

/** The `/` list's section for the commands used most, named in the user's language where it's drawn. */
internal const val COMPOSER3_MOST_USED_GROUP = "\u0000composer3-most-used"

/**
 * What the composer's [text] goes out as (the view model's send): a saved prompt's trigger phrase becomes that prompt,
 * then the chat's mode shapes it. Agent with no trigger leaves it exactly as typed.
 */
internal fun composer3Shape(
    settings: AppSettings?,
    gateway: String?,
    profile: String?,
    sessionId: String?,
    text: String,
    withAttachments: Boolean,
): Composer3Outgoing {
    val c3 = settings?.composer3 ?: return Composer3Outgoing(text)
    val expanded = if (!withAttachments) c3.triggered(text)?.text ?: text else text
    val mode = gateway?.let { c3.modeFor(composer3ChatKey(it, profile, sessionId)) } ?: Composer3Mode.Agent
    return composer3Outgoing(expanded, mode, withAttachments)
}

/** Counts one run of command [name] on [profile], for the `/` list's ranking. */
internal fun composer3CountCommand(settings: SettingsStore, profile: String?, name: String) {
    if (name.isBlank()) return
    settings.update { it.copy(composer3 = it.composer3.withSlashUse(profile, name)) }
}

/** The `/` list ranked by how often each command was run here, while Settings keeps ranking on. */
internal fun composer3RankSlash(rows: List<SlashSuggestion>, bare: Boolean, settings: AppSettings?, profile: String?): List<SlashSuggestion> {
    val c3 = settings?.composer3 ?: return rows
    if (!c3.rankSlash) return rows
    return composer3RankByUse(
        rows,
        bare,
        uses = { row -> if (row.kind == SlashKind.Option) 0 else c3.slashUseCount(profile, row.text.trim().substringBefore(' ')) },
        regroup = { it.copy(group = COMPOSER3_MOST_USED_GROUP) },
    )
}
