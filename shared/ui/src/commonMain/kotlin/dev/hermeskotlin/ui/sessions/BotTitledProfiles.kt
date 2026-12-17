package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.profiles.ProfileRoster

/**
 * This roster with each profile named by its bot's title, where the bot has one. A bot made with a name its
 * profile id can't carry (a Japanese one, say) keeps that name in `ui_meta`, which only the bot roster reads; the
 * REST profiles carry the generated id alone, so the profile picker, header and account sheet would show the id.
 */
internal fun ProfileRoster.withBotTitles(bots: List<Bot>): ProfileRoster {
    val titles = bots.mapNotNull { bot -> bot.meta.title?.trim()?.takeIf { it.isNotEmpty() }?.let { bot.name to it } }.toMap()
    if (titles.isEmpty()) return this
    return copy(profiles = profiles.map { p -> titles[p.name]?.let { p.copy(displayName = it) } ?: p })
}
