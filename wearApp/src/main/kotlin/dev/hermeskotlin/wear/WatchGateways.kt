package dev.hermeskotlin.wear

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import dev.hermeskotlin.wearlink.WatchGateway

// Ported from oriolj/herald feat/wear-gateway-switch (a5a70a829), MIT.

/**
 * In the chat list, with more than one gateway saved on the phone: the one these chats are on, a tap from the
 * others ([WatchGatewaysScreen]). Nothing from a phone too old to say ([WatchLink.gateways] empty) or with one.
 */
@Composable
internal fun WatchGatewayRow(link: WatchLink, onGateways: () -> Unit) {
    val gateways by link.gateways.collectAsState()
    val inUse = gatewayInUse(gateways) ?: return
    Button(
        onClick = onGateways,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Surface2, contentColor = Text1, secondaryContentColor = Muted),
        label = { Text(inUse.label, style = geist(14, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = { Text(stringResource(R.string.wear_port_switch_gateway), style = geist(12, color = Muted), maxLines = 1) },
    )
}

/**
 * The phone's saved gateways: a tap on one moves the phone, and the watch with it, there. One the phone isn't signed
 * in to is shown but can't be picked: it's signed in to on the phone.
 */
@Composable
internal fun WatchGatewaysScreen(link: WatchLink, onPicked: () -> Unit) {
    val gateways by link.gateways.collectAsState()
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState, modifier = Modifier.halo(OrbMood.Idle, MaterialTheme.colorScheme.primaryContainer)) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding, modifier = Modifier.fillMaxSize()) {
            item {
                Text(stringResource(R.string.wear_port_gateways), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), style = geist(17, FontWeight.SemiBold), textAlign = TextAlign.Center)
            }
            gateways.forEach { gateway ->
                item(key = gateway.url) {
                    Button(
                        onClick = {
                            link.switchGateway(gateway.url)
                            onPicked()
                        },
                        enabled = gateway.signedIn && !gateway.inUse,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).semantics { selected = gateway.inUse },
                        colors = ButtonDefaults.buttonColors(containerColor = Surface2, contentColor = Text1, secondaryContentColor = Muted),
                        icon = if (gateway.inUse) {
                            { Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) }
                        } else {
                            null
                        },
                        label = { Text(gateway.label, style = geist(14, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = gatewayNote(gateway)?.let { { Text(stringResource(it), style = geist(12, color = Muted), maxLines = 1) } },
                    )
                }
            }
        }
    }
}

/** The gateway the chat list names, with more than one saved: switching needs somewhere to go. */
internal fun gatewayInUse(gateways: List<WatchGateway>): WatchGateway? =
    gateways.takeIf { it.size > 1 }?.firstOrNull { it.inUse }

/** What a gateway's row says under its name: in use, or to be signed in to on the phone first. */
@StringRes
internal fun gatewayNote(gateway: WatchGateway): Int? = when {
    gateway.inUse -> R.string.wear_port_gateway_in_use
    !gateway.signedIn -> R.string.wear_port_gateway_sign_in
    else -> null
}
