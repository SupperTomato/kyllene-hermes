package dev.hermeskotlin.ui.chatlist4

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowUpRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.chatlist4.AwayBots
import dev.hermeskotlin.core.chatlist4.AwayBotsReader
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.profiles.Profile
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.bots.BotAvatar
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.ChatAway
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The app's reader of the other gateways' bots; null where Koin isn't up (previews, tests drawing the roster alone). */
internal fun awayBotsReaderOrNull(): AwayBotsReader? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<AwayBotsReader>() }.getOrNull()

/**
 * The other signed-in gateways' bots, for the Bots roster beside [bound]: read while [shown] (the roster on screen,
 * Settings › Across gateways › Other gateways' bots on) and not at all otherwise. Empty without the reader.
 */
@Composable
internal fun rememberAwayBots(bound: GatewayUrl, shown: Boolean): List<AwayBots> {
    val reader = remember { awayBotsReaderOrNull() } ?: return emptyList()
    LaunchedEffect(reader, bound, shown) {
        if (!shown) {
            reader.clear()
            return@LaunchedEffect
        }
        reader.watch(bound)
    }
    val away by reader.state.collectAsState()
    return if (shown) away else emptyList()
}

/**
 * The roster's "On <gateway>" sections: each other signed-in gateway's bots under its name. A tap switches to that
 * gateway and opens the bot's chat there ([onOpen]); nothing is done to a bot from here, so no action goes to the
 * wrong gateway.
 */
internal fun LazyListScope.awayBotSections(away: List<AwayBots>, onOpen: (ChatAway.Bot) -> Unit) {
    for (gateway in away) {
        if (gateway.bots.isEmpty() && !gateway.loading && !gateway.failed) continue
        item(key = "chatlist4-away:${gateway.gateway.url}") {
            AwayHeader(stringResource(Res.string.port4_chatlist4_away_section, gateway.gateway.label))
        }
        if (gateway.bots.isEmpty()) {
            item(key = "chatlist4-away-note:${gateway.gateway.url}") {
                Text(
                    stringResource(if (gateway.failed) Res.string.port4_chatlist4_away_failed else Res.string.port4_chatlist4_away_loading),
                    style = Theme[typography][bodySmall],
                    color = if (gateway.failed) Theme[colors][warning] else Theme[colors][textTertiary],
                    modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
                )
            }
        }
        items(gateway.bots, key = { "chatlist4-away:${gateway.gateway.url}:${it.name}" }) { profile ->
            AwayBotRow(profile, gateway.gateway.label) {
                onOpen(ChatAway.Bot(gateway.gateway, profile.name, profile.label))
            }
        }
    }
}

/** A section's label, as the roster's own are: sentence case at the page's edge. */
@Composable
internal fun AwayHeader(title: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).padding(start = 12.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = Theme[typography][label],
            color = Theme[colors][textTertiary],
            modifier = Modifier.weight(1f).semantics {
                heading()
                contentDescription = title
            },
        )
    }
}

/** Another gateway's bot: its face, its name and where it is; the arrow says a tap goes over to that gateway. */
@Composable
internal fun AwayBotRow(profile: Profile, gatewayLabel: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    val bot = remember(profile) { Bot(name = profile.name, isDefault = profile.isDefault, displayName = profile.displayName, description = profile.description) }
    val openLabel = stringResource(Res.string.port4_chatlist4_away_open, profile.label, gatewayLabel)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .heightIn(min = 60.dp)
            .glass(shape)
            .clip(shape)
            .clickable(onClickLabel = openLabel, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BotAvatar(bot, null, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                profile.label,
                style = Theme[typography][body].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(gatewayLabel, profile.description?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" \u00B7 "),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        UnstyledIcon(Lucide.ArrowUpRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
}
