package dev.hermeskotlin.core.uicards4

import dev.hermeskotlin.core.capabilities.CapabilitiesApi
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The skill that teaches Hermes the ```ui card format, shipped inside the app and written on the gateway only when the
 * user taps Install in Settings (`POST /api/skills`). Luna can't change Hermes's system prompt; without the skill the
 * cards still draw, but the agent has no reason to write them.
 */
object UiCardsSkill {
    const val NAME = "luna-ui-cards"

    /** Bumped when [CONTENT] changes; the installed copy's `version:` line tells whether it is older. */
    const val VERSION = "1"

    /** The frontmatter description stays within the gateway's 60-character skill-index limit. */
    const val DESCRIPTION = "Use when replying in Luna with data: draw ```ui cards."

    val CONTENT: String = """
        ---
        name: $NAME
        description: "$DESCRIPTION"
        version: $VERSION
        metadata:
          hermes:
            tags: [luna, ui, cards]
        ---

        # Cards in Luna replies

        Luna (the user's phone and desktop app) draws a fenced code block whose language is `ui` as native cards. If
        the JSON is not valid, Luna shows the block as ordinary code, so a mistake is harmless. Other apps show it as
        code: use it only when the user chats from Luna.

        ## Rules

        - One ` ```ui ` fence. The body is one JSON object (a component tree) or a JSON array (drawn as a stack).
        - Data only: no HTML, scripts, SVG, expressions or templates. Every value is a literal you computed.
        - Put the card after the sentence that introduces it. Do not repeat its data in prose.
        - At most 200 components, depth 12, tables 50 rows x 8 columns, charts 200 points, strings 4,000 characters.
        - Prefer a card when the reply would otherwise be a comparison, a set of figures, a form or next-step buttons.

        ## Example

        ```ui
        {
          "type": "card",
          "title": "Estimate",
          "children": [
            {"type": "metric", "label": "Total", "value": "$464", "note": "per month"},
            {"type": "table", "columns": ["Item", "Cost"], "rows": [["Seats", "$290"], ["Add-ons", "$174"]]},
            {"type": "slider", "id": "seats", "label": "Seats", "min": 1, "max": 50, "value": 12},
            {"type": "button", "text": "Recalculate", "action": {"kind": "send", "event": "Recalculate the estimate"}}
          ]
        }
        ```

        ## Components

        Layout: `card` (title), `stack`, `row`, `grid` (columns 1-6), `divider`.
        Content: `text` (text, tone), `heading` (text), `callout` (title, text, tone), `metric` (label, value, note,
        tone), `badge` (text, tone), `table` (columns, rows), `chart` (kind bar|line|area|pie|donut, labels, series
        `[{name, values}]`, unit), `list` (items: strings or `{title, detail}`), `progress` (label, value, max),
        `code` (text, language).
        Inputs: `choice` (id, label, options, value), `slider` (id, label, min, max, step, value), `toggle` (id, label,
        value), `checklist` (id, label, options, values).
        Actions: `button` (text, tone, action).

        Tones: `neutral`, `good`, `warn`, `bad`, `info`.

        ## Buttons

        - `{"kind": "send", "event": "Show cheaper plans"}`: on the user's tap, Luna sends the event (or the action's
          `text`) as the user's next message, followed by one `- label: value` line per input on the card.
        - `{"kind": "copy", "text": "..."}`: copies the text.
        - `{"kind": "open", "url": "https://..."}`: opens an http, https or mailto address.

        Write the event as the words the user would say. Nothing is sent until the user taps.
    """.trimIndent()

    /** The `version:` an installed SKILL.md declares, or null. */
    fun versionOf(content: String): String? =
        Regex("""(?m)^version:\s*"?([^"\s]+)"?\s*$""").find(content.substringBefore("\n---", content))?.groupValues?.get(1)
}

/** Where the cards skill stands on one gateway profile. */
sealed interface UiCardsSkillState {
    data object Missing : UiCardsSkillState
    data object Installed : UiCardsSkillState

    /** Written on the gateway but switched off there. */
    data object Disabled : UiCardsSkillState

    data class Failed(val message: String) : UiCardsSkillState
}

/** Reads, writes and switches the cards skill through the dashboard's skill routes, only on the user's tap. */
class UiCardsSkillApi(private val client: HttpClient, private val capabilities: CapabilitiesApi = CapabilitiesApi(client)) {

    suspend fun state(url: GatewayUrl, profile: String?): UiCardsSkillState = guarded {
        when (val skills = capabilities.skills(url, profile)) {
            is ApiResult.Success -> {
                val skill = skills.value.firstOrNull { it.name == UiCardsSkill.NAME }
                when {
                    skill == null -> UiCardsSkillState.Missing
                    skill.enabled -> UiCardsSkillState.Installed
                    else -> UiCardsSkillState.Disabled
                }
            }
            else -> UiCardsSkillState.Failed(skills.reason())
        }
    }

    /** Creates the bundled skill for [profile], then checks the gateway's copy. */
    suspend fun install(url: GatewayUrl, profile: String?): UiCardsSkillState = guarded {
        val before = state(url, profile)
        if (before != UiCardsSkillState.Missing) return@guarded before
        val written = apiCall {
            client.post(url.resolve("api/skills")) {
                profile?.takeIf { it.isNotBlank() }?.let { parameter("profile", it) }
                setBody(TextContent(body(profile), ContentType.Application.Json))
            }
        }
        val now = state(url, profile)
        if (now == UiCardsSkillState.Missing && written !is ApiResult.Success) UiCardsSkillState.Failed(written.reason()) else now
    }

    /** Off leaves the skill on the gateway, switched off; on switches it back on. */
    suspend fun setEnabled(url: GatewayUrl, profile: String?, on: Boolean): UiCardsSkillState = guarded {
        when (val result = capabilities.setSkillEnabled(url, profile, UiCardsSkill.NAME, on)) {
            is ApiResult.Success -> state(url, profile)
            else -> UiCardsSkillState.Failed(result.reason())
        }
    }

    private fun body(profile: String?): String = buildJsonObject {
        put("name", UiCardsSkill.NAME)
        put("content", UiCardsSkill.CONTENT)
        profile?.takeIf { it.isNotBlank() }?.let { put("profile", it) }
    }.toString()

    private fun ApiResult<*>.reason(): String = when (this) {
        is ApiResult.Failed -> message.ifBlank { "HTTP $status" }
        is ApiResult.Unavailable -> message.ifBlank { "unavailable" }
        ApiResult.SessionExpired, ApiResult.InvalidCredentials -> "sign in again"
        ApiResult.RateLimited -> "rate limited"
        is ApiResult.Success -> ""
    }

    private suspend fun guarded(block: suspend () -> UiCardsSkillState): UiCardsSkillState = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        UiCardsSkillState.Failed(e.message ?: e::class.simpleName.orEmpty())
    }
}
