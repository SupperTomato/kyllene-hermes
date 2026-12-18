package dev.hermeskotlin.ui.chatlist4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chatlist4.RelaySupport
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** Under the relay's switch: whether it runs, and each signed-in gateway's answer to the relay's calls. */
@Composable
internal fun RelayStatusLines() {
    val relay = remember { botRelayOrNull() } ?: return
    val status by relay.status.collectAsState()
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            stringResource(
                when {
                    status.running -> Res.string.port4_chatlist4_relay_running
                    else -> Res.string.port4_chatlist4_relay_waiting
                },
                status.delivered,
            ),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
        )
        for (gateway in status.gateways.values.sortedBy { it.label.lowercase() }) {
            val word = when (gateway.support) {
                RelaySupport.Supported -> stringResource(Res.string.port4_chatlist4_relay_gw_ok)
                RelaySupport.Unsupported -> stringResource(Res.string.port4_chatlist4_relay_gw_missing)
                RelaySupport.Unknown -> stringResource(Res.string.port4_chatlist4_relay_gw_checking)
            }
            Text(
                "${gateway.label} \u00B7 $word",
                style = Theme[typography][caption],
                color = if (gateway.support == RelaySupport.Unsupported) Theme[colors][warning] else Theme[colors][textTertiary],
            )
        }
    }
}
