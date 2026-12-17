package dev.hermeskotlin.android.entry3

import android.content.Context
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.phone.PhoneConfirmations
import dev.hermeskotlin.core.entry3.Entry3AgentSettings
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.koin.core.context.GlobalContext

/**
 * `phone_app_settings` (R3-8-10, after Talaria's HermesChanges, MIT): Hermes lists the app settings the user shared with
 * it, and asks to change one. Every change is put to the user (always, whatever was allowed before, and only with the
 * phone unlocked), and applies only on Allow; the agent is told whether it was applied, refused or left unanswered.
 * Only the settings on [Entry3AgentSettings.ALL] that the user ticked can be reached: no security or privacy setting is
 * on that list.
 */
internal class Entry3SettingsTool(private val context: Context, private val confirmations: PhoneConfirmations) {

    private fun store(): SettingsStore = GlobalContext.get().get()

    suspend fun run(args: JsonObject): JsonElement {
        val store = store()
        val now = store.settings.value ?: throw PhoneToolException("Kyllene's settings aren't read yet. Try again.")
        if (!now.entryAutomation3.agentSettings) {
            throw PhoneToolException("The user hasn't let Hermes change Kyllene's settings (Settings › Phone › Triggers and shortcuts).")
        }
        val request = Entry3AgentSettings.parse(args)
            ?: throw PhoneToolException("Use {\"action\":\"list\"}, or {\"action\":\"set\",\"key\":…,\"value\":…}.")
        return when (request) {
            Entry3AgentSettings.Request.List -> Entry3AgentSettings.listJson(now)
            is Entry3AgentSettings.Request.Change -> change(store, request.key, request.value)
        }
    }

    private suspend fun change(store: SettingsStore, key: String, raw: String): JsonElement {
        val before = store.settings.value ?: throw PhoneToolException("Kyllene's settings aren't read yet.")
        Entry3AgentSettings.refusal(before, key, raw)?.let {
            return Entry3AgentSettings.resultJson(Entry3AgentSettings.Outcome.Refused, key, null, null, it)
        }
        val setting = Entry3AgentSettings.byKey(key)!!
        val value = setting.normalize(raw)!!
        val previous = setting.value(before)
        if (value == previous) return Entry3AgentSettings.resultJson(Entry3AgentSettings.Outcome.Unchanged, key, value, previous)
        val what = context.getString(R.string.ea3_settings_question, setting.title, previous, value)
        return try {
            confirmations.confirm(
                PhoneTool.KylleneSettings,
                what,
                title = context.getString(R.string.ea3_settings_question_title),
                always = true,
            ) {
                // Checked again at Allow: the user may have unticked it meanwhile.
                store.update { current ->
                    if (Entry3AgentSettings.refusal(current, key, value) != null) current else setting.set(current, value) ?: current
                }
            }
            val applied = store.settings.value?.let(setting::value) == value
            Entry3AgentSettings.resultJson(if (applied) Entry3AgentSettings.Outcome.Applied else Entry3AgentSettings.Outcome.Refused, key, value, previous)
        } catch (e: PhoneToolException) {
            val said = e.message.orEmpty()
            val outcome = if ("said no" in said) Entry3AgentSettings.Outcome.Refused else Entry3AgentSettings.Outcome.Dismissed
            Entry3AgentSettings.resultJson(outcome, key, value, previous, said.ifBlank { null })
        }
    }
}
