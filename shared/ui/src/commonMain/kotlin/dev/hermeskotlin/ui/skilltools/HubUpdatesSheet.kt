package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun HubUpdatesSheet(gateway: SavedGateway, profile: String?, onDismiss: () -> Unit, onUpdated: () -> Unit) {
    val model: HubUpdatesViewModel = koinViewModel(key = "st3-hub-updates-${profile ?: "default"}")
    LaunchedEffect(gateway, profile) {
        model.onUpdated = onUpdated
        model.unbind()
        model.bind(gateway.gatewayUrl, profile)
    }
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.st3_updates_title), stringResource(Res.string.st3_updates_detail))
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val updates = state.updates
            when {
                state.checking -> Text(stringResource(Res.string.st3_updates_checking), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                state.loadError != null -> Text(noticeText(state.loadError!!), style = Theme[typography][bodySmall], color = Theme[colors][danger])
                updates == null -> Unit
                updates.isEmpty() -> Text(stringResource(Res.string.st3_updates_none), style = Theme[typography][bodySmall], color = Theme[colors][success])
                else -> {
                    Text(pluralStringResource(Res.plurals.st3_updates_count, updates.size, updates.size), style = Theme[typography][body], color = Theme[colors][text])
                    for (u in updates) {
                        Column {
                            Text(u.name, style = Theme[typography][code], color = Theme[colors][text])
                            Text(listOf(u.source, u.identifier).filter { it.isNotBlank() }.joinToString(" · "), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                        }
                    }
                }
            }
            AdminNoticeLine(notice)
        }
        AdminButtons {
            Button(stringResource(Res.string.st3_updates_check_again), onClick = model::refresh, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.RefreshCw, enabled = !state.checking && busy == null)
            if (!state.updates.isNullOrEmpty()) {
                Button(
                    pluralStringResource(Res.plurals.st3_updates_update_n, state.updates!!.size, state.updates!!.size),
                    onClick = { asking = true },
                    size = ButtonSize.Small,
                    loading = busy == "update",
                    enabled = busy == null,
                )
            }
        }
    }
    val names = state.updates.orEmpty().joinToString(", ") { it.name }
    Dialog(
        visible = asking,
        onDismissRequest = { asking = false },
        title = stringResource(Res.string.st3_updates_title),
        message = if (profile != null) stringResource(Res.string.st3_updates_ask_profile, names, profile) else stringResource(Res.string.st3_updates_ask, names),
        actions = {
            dev.hermeskotlin.ui.admin.LunaHermesActions(alignment = androidx.compose.ui.Alignment.End) {
                Button(stringResource(Res.string.common_cancel), onClick = { asking = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.st3_updates_confirm), onClick = {
                    asking = false
                    model.updateAll()
                }, size = ButtonSize.Small)
            }
        },
    )
}
