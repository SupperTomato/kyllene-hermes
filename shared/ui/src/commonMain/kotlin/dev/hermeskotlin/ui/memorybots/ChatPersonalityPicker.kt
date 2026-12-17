package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.memorybots.ChatPersonalities
import dev.hermeskotlin.core.memorybots.ChatPersonality
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Whether the chat menu's personality sheet is open, and what was put on this chat from it. */
class ChatPersonalityPanel {
    var open by mutableStateOf(false)
    var applied by mutableStateOf<String?>(null)
}

@Composable
fun rememberChatPersonalityPanel(): ChatPersonalityPanel = remember { ChatPersonalityPanel() }

private fun configApi(): ConfigApi? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ConfigApi>() }.getOrNull()

/** The chat menu's row: Personality for this chat. Not to be mixed up with display overrides, which are this app's. */
@Composable
fun ChatPersonalityMenuAction(panel: ChatPersonalityPanel, dismiss: () -> Unit) {
    if (remember { configApi() } == null) return
    SheetAction(stringResource(Res.string.mbots_personality_menu), Lucide.Sparkles, {
        dismiss()
        panel.open = true
    })
}

/**
 * The chat's personality sheet, after adebnar/hermes-android's persona sheet: the gateway's personalities (Hermes's
 * own and the profile's config `personalities`, with their descriptions), the one in use marked, and None. Picking
 * one runs `/personality <name>` in this chat ([run] takes the command's name and argument); Hermes applies it to
 * the chat at once and keeps it as the profile's default for new chats, which the sheet says.
 */
@Composable
fun ChatPersonalityOverlay(panel: ChatPersonalityPanel, gateway: GatewayUrl, profile: String?, run: (String, String) -> Unit) {
    val api = remember { configApi() } ?: return
    var config by remember { mutableStateOf<ApiResult<JsonObject>?>(null) }
    LaunchedEffect(panel.open, gateway, profile) {
        if (panel.open) {
            config = null
            config = api.values(gateway, profile)
        }
    }
    BottomSheet(visible = panel.open, onDismiss = { panel.open = false }) {
        SheetHeader(stringResource(Res.string.mbots_personality_title), stringResource(Res.string.mbots_personality_detail))
        when (val c = config) {
            null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
            is ApiResult.Success -> {
                val list = remember(c.value) { ChatPersonalities.of(c.value) }
                val current = panel.applied ?: ChatPersonalities.current(c.value)
                val pick: (String) -> Unit = { name ->
                    val (command, arg) = ChatPersonalities.command(name)
                    run(command, arg)
                    panel.applied = name
                    panel.open = false
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                    item { PersonalityRow(stringResource(Res.string.mbots_personality_none), stringResource(Res.string.mbots_personality_none_detail), current.isEmpty()) { pick("") } }
                    items(list, key = { it.name }) { p: ChatPersonality ->
                        PersonalityRow(p.name, p.description + if (p.custom) " · " + stringResource(Res.string.mbots_personality_custom) else "", p.name == current) { pick(p.name) }
                    }
                }
            }
            else -> Text(c.errorMessage.orEmpty(), style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(18.dp))
        }
    }
}

@Composable
private fun PersonalityRow(name: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(name.replaceFirstChar { it.uppercase() }, style = Theme[typography][body], color = Theme[colors][text])
            if (detail.isNotBlank()) Text(detail, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2)
        }
        if (selected) UnstyledIcon(Lucide.Check, contentDescription = stringResource(Res.string.mbots_personality_current), tint = Theme[colors][accent], modifier = Modifier.size(18.dp))
    }
}
