package dev.hermeskotlin.core.agents4

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.skilltools.SkillsExtrasApi
import dev.hermeskotlin.core.storage.KeyValueStore

/** Whether the Luna skill is on the gateway, and whether it is the text this version of the app carries. */
enum class LunaSkillState { Unknown, Missing, Installed, Outdated }

/**
 * A skill that teaches Hermes about Luna, the app the user talks to it through: what Luna is, where its settings and
 * pages are, what its notices mean, and how to help with it. Luna offers it once per gateway and installs it only on
 * the user's yes, through the same skill-writing route its Skills page uses (`POST /api/skills`, skill_manage's own
 * write path). The text is our own (the idea is hermes-vox's AppSkill, GPL-3.0: no text taken) and holds nothing about
 * the user: no names, hosts or accounts.
 */
class LunaSkill(private val skills: SkillsExtrasApi, private val store: KeyValueStore) {

    suspend fun state(url: GatewayUrl): LunaSkillState = when (val found = skills.content(url, null, NAME)) {
        is ApiResult.Success -> if (found.value.content.contains(VERSION_MARK)) LunaSkillState.Installed else LunaSkillState.Outdated
        is ApiResult.Failed -> if (found.status == 404) LunaSkillState.Missing else LunaSkillState.Unknown
        else -> LunaSkillState.Unknown
    }

    /** Puts the skill on [url]'s launch profile; the gateway's own words when it refuses. */
    suspend fun install(url: GatewayUrl): ApiResult<Unit> = when (val made = skills.create(url, null, NAME, TEXT, CATEGORY)) {
        is ApiResult.Success -> ApiResult.Success(Unit)
        is ApiResult.Failed -> made
        is ApiResult.Unavailable -> made
        ApiResult.InvalidCredentials -> ApiResult.InvalidCredentials
        ApiResult.SessionExpired -> ApiResult.SessionExpired
        ApiResult.RateLimited -> ApiResult.RateLimited
    }

    /** Whether the one-time offer was answered for [url] (yes or not now). */
    suspend fun offered(url: GatewayUrl): Boolean = store.get(offerKey(url)) != null

    suspend fun markOffered(url: GatewayUrl, accepted: Boolean) = store.put(offerKey(url), if (accepted) "yes" else "no")

    private fun offerKey(url: GatewayUrl) = "agents4.luna_skill_offered.${url.value}"

    companion object {
        const val NAME = "luna-app"
        const val CATEGORY = "apps"
        const val VERSION_MARK = "luna-skill-version: 1"

        /** The SKILL.md Luna installs. Keep it free of anything about the user: it is the same for everyone. */
        val TEXT: String = """
---
name: luna-app
description: "Use when the user asks about Luna, the app they talk to you through: where a setting or page is, what a notice means, how to set something up."
metadata:
  hermes:
    tags: [luna, app, help]
---

# Luna, the app the user talks to you through

<!-- $VERSION_MARK -->

Luna is an open-source client for Hermes: an Android phone app (with a Wear OS watch app) and a Linux desktop app.
The user reaches you, Hermes, through it. Luna is the app's name; you are still Hermes inside it. It connects to the
user's own Hermes gateway and uses the gateway's normal routes and RPCs, so what you can do there (skills, memory,
routines, tools) is what Luna shows.

## How to help
- Answer "where is that setting?" with the path below, written as Luna names it: Settings › Chats › Reading.
- If you aren't sure a row exists in their version, say where it most likely is and suggest Settings' search (the
  magnifier at the top of Settings), which finds every row by its words.
- Never ask for passwords, keys or codes in the chat. Sign-ins happen on Luna's own screens.
- Don't invent buttons. When something isn't in Luna, say so, and offer to do it yourself on the gateway if you can.

## The main screens
- **Chats**: the sidebar lists chats; each bot has one permanent Bot Chat on the Bots side of the sidebar. A long press
  on a bot's card opens its menu: pin, hide, new chat, routines, start fresh, edit, duplicate, delete, pause or resume
  the bot, and its screen where the gateway offers one.
- **In a chat**: the composer at the bottom (attach, voice, send). The chat's menu has its Checkpoints (snapshots of
  the working folder before you changed files, each with its diff and Restore, and the whole session's changes at the
  top), usage, running processes and the session's controls.
- **Talk**: a hands-free voice conversation with you. Dictation types what the user says into the composer.
- **Capabilities**: skills (with the curator, Teach a skill, bundles, and Learned this week: what you made or improved
  lately), toolsets and MCP servers.
- **Journey**: what you learned over time, skills and memories, as a map; a memory or skill can be edited or deleted
  there.
- **Inbox, routines and insights**: replies from scheduled routines, the routines themselves (each bot's from its
  menu), and usage insights.

## Settings (the gear in the sidebar)
- **Account & gateways**: the gateway Luna is signed in to, check the connection, switch gateway, sign out, the
  gateway admin pages (models, providers, keys, memory, plugins, logs, maintenance), and the Nous Portal entry.
- **Appearance**: Night or Dawn, the accent, the sky, fonts, the gateway's skin, bot faces, the sidebar's pages.
- **Chats**: Reading (text size, timestamps), Replies (how replies are drawn: cards, charts, diagrams), Composer
  (sending, saved prompts, scheduling), Models, Chat list, Events, A bot's browser or screen.
- **Voice**: Talk, Dictation, Wake phrase (phone), Read aloud, Speech engines.
- **Notifications**: alerts, quiet hours, approvals and calls from Hermes, the emergency stop.
- **Phone & devices** (phone): Phone tools you may use on the phone (each asked for or allowed per agent), connected
  devices such as the watch, sensitive powers (all off until switched on).
- **Shortcuts & automation**: triggers, share actions, quick settings tiles, the assistant gesture.
- **Privacy & security**: app lock, saved logins (the gateway's vault), what is shared.
- **Backup & sync**, **About Luna** (version, updates, credits), **Desktop** (on the computer: tray, hotkeys, zoom).

## What Luna's notices mean
- "Needs you": a bot is waiting on an approval or a question, or a routine of its failed.
- "Paused": the user paused that bot from its menu; its routines are off until Resume, which switches back on exactly
  the ones that were on.
- "This needs a gateway update" or "needs the … plugin": Luna found the gateway lacks a route or plugin for that
  feature. Point the user to their gateway's update or the named plugin; it is not something to fix in the app.
- The emergency stop (Notifications): phone actions are refused and, at its top level, every running turn is
  interrupted and every routine paused until the user resumes it.
""".trimIndent() + "\n"
    }
}
