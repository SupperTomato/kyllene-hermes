package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Dictation3Settings
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Voice, round 3 of dictation and voice capture in the composer. Starts with a divider; shown with Dictation
 * on, as the composer's mic is.
 */
@Composable
internal fun Dictation3SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gatewayUrl: String? = null) {
    if (!settings.dictation) return
    val d3 = settings.dictation3
    fun change(block: (Dictation3Settings) -> Dictation3Settings) = onUpdate { it.copy(dictation3 = block(it.dictation3)) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.dict3_carry),
        detail = stringResource(Res.string.dict3_carry_detail),
        checked = d3.carryOn,
        onCheckedChange = { on -> change { it.copy(carryOn = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.dict3_auto_send),
        detail = stringResource(Res.string.dict3_auto_send_detail),
        checked = d3.autoSend,
        onCheckedChange = { on -> change { it.copy(autoSend = on) } },
    )
    Dictation3ScriptRow(settings, onUpdate)
    Divider()
    SwitchRow(
        title = stringResource(Res.string.dict3_oneway_setting),
        detail = stringResource(Res.string.dict3_oneway_setting_detail),
        checked = d3.oneWay,
        onCheckedChange = { on -> change { it.copy(oneWay = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.dict3_memo_hold),
        detail = stringResource(Res.string.dict3_memo_hold_detail),
        checked = d3.holdSendMemo,
        onCheckedChange = { on -> change { it.copy(holdSendMemo = on) } },
    )
    if (d3.holdSendMemo) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.dict3_memo_words_setting),
            detail = stringResource(Res.string.dict3_memo_words_setting_detail),
            checked = d3.memoWords,
            onCheckedChange = { on -> change { it.copy(memoWords = on) } },
        )
        Divider()
        SwitchRow(
            title = stringResource(Res.string.dict3_memo_send_release),
            detail = stringResource(Res.string.dict3_memo_send_release_detail),
            checked = d3.memoSendOnRelease,
            onCheckedChange = { on -> change { it.copy(memoSendOnRelease = on) } },
        )
    }
    // Notes captured now, put together into one prompt later (Dictation3NotesInbox.kt).
    Dictation3NotesRow(gatewayUrl)
    // Dictations kept with their audio to play back and correct (Dictation3Review.kt).
    Dictation3ReviewRows(settings, onUpdate)
}
