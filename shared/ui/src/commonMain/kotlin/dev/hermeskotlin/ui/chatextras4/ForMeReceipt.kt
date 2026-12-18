package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.chat.ToolReceipt
import dev.hermeskotlin.core.chatextras4.ForMeFiledCalls
import dev.hermeskotlin.core.chatextras4.ForMeTask
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Steps Hermes asked the user to do (`request_human_task`): the card lists them. With Settings › Chats › Replies ›
 * "Hermes can add to For me" on, they go on this chat's For me list by themselves (once per call); off (the default),
 * Add puts them there on a tap.
 */
@Composable
internal fun ForMeReceipt(callId: String, receipt: ToolReceipt.ForMe) {
    val chat = LocalChatExtras4Chat.current
    val auto = LocalAppSettings.current.forMeFromHermes
    val filedCalls = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ForMeFiledCalls>() }.getOrNull() }
    var filed by remember(callId) { mutableStateOf(false) }
    val key = chat?.forMeKey
    val store = chat?.forMe
    LaunchedEffect(callId, key, auto) {
        if (filedCalls == null || key == null || store == null) return@LaunchedEffect
        filed = filedCalls.filed(callId)
        if (!filed && auto && filedCalls.claim(callId)) {
            store.addAll(key, receipt.items, ForMeTask.BY_AGENT)
            filed = true
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ReceiptCard(receipt)
        if (key != null && store != null && filedCalls != null) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), horizontalArrangement = Arrangement.Start) {
                if (filed) {
                    Button(stringResource(Res.string.cx4_forme_added), onClick = { chat.forMeOpen = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.ListChecks)
                } else {
                    Button(
                        pluralStringResource(Res.plurals.cx4_forme_add_steps, receipt.items.size, receipt.items.size),
                        onClick = {
                            chat.scope.launch {
                                if (filedCalls.claim(callId)) store.addAll(key, receipt.items, ForMeTask.BY_AGENT)
                                filed = true
                            }
                        },
                        variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.ListChecks,
                    )
                }
            }
        }
    }
}

/** Settings › Chats › Replies: whether Hermes may add to For me by itself, in plain words. */
@Composable
fun ChatExtras4SettingsGroup(settings: dev.hermeskotlin.core.settings.AppSettings, onUpdate: ((dev.hermeskotlin.core.settings.AppSettings) -> dev.hermeskotlin.core.settings.AppSettings) -> Unit) {
    dev.hermeskotlin.ui.settings.LunaGroup(stringResource(Res.string.cx4_forme_title)) {
        dev.hermeskotlin.ui.settings.SwitchRow(
            title = stringResource(Res.string.cx4_forme_setting),
            detail = stringResource(Res.string.cx4_forme_setting_detail),
            checked = settings.forMeFromHermes,
            onCheckedChange = { on -> onUpdate { it.copy(forMeFromHermes = on) } },
            icon = Lucide.ListChecks,
        )
    }
}
