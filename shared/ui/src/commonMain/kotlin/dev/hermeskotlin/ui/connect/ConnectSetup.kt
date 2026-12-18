package dev.hermeskotlin.ui.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.QrCode
import com.composables.icons.lucide.Radar
import com.composables.icons.lucide.Server
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.gateway.LanGateway
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Reads a QR code with the camera, where the app has a scanner (the Android app's `full` build sets one: Google's code
 * scanner, which needs no camera permission). Null elsewhere: the F-Droid build, where the phone's own camera app opens
 * a setup link instead, and the desktop, which shows the codes rather than reading them.
 */
object ConnectQrScanners {
    /** Returns the text the code holds, or null when nothing was scanned. */
    var scanner: (suspend () -> String?)? = null
}

/** What the "Search this network" button found, or is finding. */
sealed interface LanSearchUi {
    data object Idle : LanSearchUi
    data object Searching : LanSearchUi
    data class Found(val gateways: List<LanGateway>) : LanSearchUi
}

/**
 * Under the address: where it came from when a setup link filled it, then the other ways in on one card: Scan a code
 * from another device (where the app can) and Search this network, with the gateways the search found to pick from.
 */
@Composable
internal fun ConnectSetupHelpers(
    link: ConnectLink?,
    lan: LanSearchUi,
    onScanned: (String) -> Unit,
    onSearch: () -> Unit,
    onPick: (LanGateway) -> Unit,
    scanner: (suspend () -> String?)? = ConnectQrScanners.scanner,
) {
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (link != null) LinkCard(link)
        LunaOnboardingGroup(stringResource(Res.string.luna_onb_ways)) {
            if (scanner != null) {
                LunaOnboardingRow(
                    Lucide.QrCode,
                    LunaOnbTint.connect,
                    stringResource(Res.string.luna_onb_scan_title),
                    stringResource(Res.string.luna_onb_scan_detail),
                    onClick = { scope.launch { scanner()?.let(onScanned) } },
                )
                LunaOnboardingDivider()
            }
            val searching = lan == LanSearchUi.Searching
            val spinner: @Composable () -> Unit = { Spinner(Modifier.size(18.dp)) }
            LunaOnboardingRow(
                Lucide.Radar,
                LunaOnbTint.voice,
                stringResource(Res.string.luna_onb_search_title),
                stringResource(if (searching) Res.string.luna_onb_searching else Res.string.luna_onb_search_detail),
                onClick = onSearch.takeIf { !searching },
                trailing = spinner.takeIf { searching },
            )
            if (lan is LanSearchUi.Found) {
                LunaOnboardingDivider()
                if (lan.gateways.isEmpty()) {
                    Text(
                        stringResource(Res.string.port2_connect_search_none),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textSecondary],
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                    )
                } else {
                    lan.gateways.forEachIndexed { i, gateway ->
                        if (i > 0) LunaOnboardingDivider()
                        FoundGateway(gateway) { onPick(gateway) }
                    }
                }
            }
        }
    }
}

/** The setup link that filled the address: where it points, and what happens next. */
@Composable
private fun LinkCard(link: ConnectLink) {
    Surface(Modifier.fillMaxWidth()) {
        LunaOnboardingRow(
            Lucide.Link,
            Theme[colors][accent],
            stringResource(Res.string.port2_connect_from_link, link.name ?: link.url.substringAfter("://")),
            stringResource(if (link.sessionToken != null) Res.string.port2_connect_from_link_token else Res.string.port2_connect_from_link_check),
        )
    }
}

@Composable
private fun FoundGateway(gateway: LanGateway, onClick: () -> Unit) {
    LunaOnboardingRow(
        Lucide.Server,
        LunaOnbTint.network,
        gateway.url.substringAfter("://"),
        listOfNotNull(
            gateway.version?.let { stringResource(Res.string.port2_connect_found_version, it) },
            stringResource(if (gateway.authRequired) Res.string.port2_connect_found_sign_in else Res.string.port2_connect_found_open),
        ).joinToString(" · "),
        onClick = onClick,
    )
}
