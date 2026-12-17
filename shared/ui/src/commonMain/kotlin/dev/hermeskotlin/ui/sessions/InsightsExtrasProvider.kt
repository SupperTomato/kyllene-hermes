package dev.hermeskotlin.ui.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.insights.usageCsv
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.gateways.savedLabel
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/**
 * Gives the Insights page its extras ([LocalInsightsExtras]) and hands [content] the page's state, with every
 * profile's usage in it while that view is on.
 */
@Composable
internal fun ProvideInsightsExtras(
    gateway: SavedGateway,
    profile: String?,
    state: InsightsUiState,
    onOpenChat: ((String, String?) -> Unit)?,
    viewModel: InsightsExtrasViewModel = koinViewModel(),
    content: @Composable (InsightsUiState) -> Unit,
) {
    LaunchedEffect(gateway, profile, state.period) { viewModel.bind(gateway, profile, state.period.days) }
    // A refresh of the page's report refreshes the extras with it.
    LaunchedEffect(state.loading) { if (state.loading) viewModel.refresh() }
    val extras = viewModel.state.collectAsStateWithLifecycle().value
    val actions = rememberMediaActions()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var poster by remember { mutableStateOf<UsagePosterData?>(null) }
    val who = profile ?: gateway.savedLabel() ?: "Hermes"
    val host = InsightsExtrasHost(
        state = extras,
        setAllProfiles = viewModel::setAllProfiles,
        updateSettings = viewModel::updateSettings,
        onOpenChat = onOpenChat,
        exportCsv = { days ->
            val csv = usageCsv(days)
            val name = "hermes-usage-${days.firstOrNull()?.day.orEmpty()}-${days.lastOrNull()?.day.orEmpty()}.csv"
            scope.launch {
                // On the clipboard for a spreadsheet, and saved as a file.
                clipboard.setClipEntry(plainTextClipEntry(csv))
                actions.save(csv.encodeToByteArray(), name)
            }
        },
        shareCard = { report ->
            val range = listOfNotNull(report.daily.firstOrNull()?.day, report.daily.lastOrNull()?.day).distinct().joinToString(" – ")
            poster = report.posterData(if (extras.allProfiles) "Hermes" else who, range)
        },
    )
    CompositionLocalProvider(LocalInsightsExtras provides host) {
        content(state.withAllProfiles(extras))
    }
    UsagePosterDialog(poster, onDismiss = { poster = null })
}
