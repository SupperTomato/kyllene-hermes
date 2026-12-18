package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.GraduationCap
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.capabilities.Toolset
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.skilltools.CuratorState
import dev.hermeskotlin.core.skilltools.CuratorStatus
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.components.relativeTime
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Which of this area's pages is open over the Capabilities page. */
class SkillToolsPages {
    var teach by mutableStateOf(false)
    var bundles by mutableStateOf(false)
    var toolset by mutableStateOf<Toolset?>(null)
}

@Composable
fun rememberSkillToolsPages(): SkillToolsPages = remember { SkillToolsPages() }

/**
 * The top of the Skills tab: the curator's card, then Teach a skill and Bundles. [onSkillsChanged] reads the list again
 * after a curator pass.
 */
@Composable
fun SkillUpkeepStrip(gateway: SavedGateway, profile: String?, pages: SkillToolsPages, onSkillsChanged: () -> Unit) {
    val model: CuratorViewModel = koinViewModel(key = "st3-curator-${profile ?: "default"}")
    LaunchedEffect(gateway, profile) {
        model.onRunEnded = onSkillsChanged
        model.bind(gateway.gatewayUrl, profile)
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The one-time offer of a skill about Luna, until it's answered (agents4/LunaSkillOffer.kt).
        dev.hermeskotlin.ui.agents4.LunaSkillOfferCard(gateway.gatewayUrl)
        CuratorCard(model)
        FlowRow(Modifier.padding(start = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(stringResource(Res.string.st3_teach_open), onClick = { pages.teach = true }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.GraduationCap)
            Button(stringResource(Res.string.st3_bundles_open), onClick = { pages.bundles = true }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Layers)
            // What Hermes made or improved this week (agents4/LearnedThisWeekPage.kt).
            dev.hermeskotlin.ui.agents4.LearnedThisWeekButton(gateway.gatewayUrl, profile)
        }
    }
}

/** The curator: its state and schedule, Pause, the AI merge pass and Run now, each asked about first. */
@Composable
private fun CuratorCard(model: CuratorViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    if (state.unsupported) return
    val status = state.status
    Section(stringResource(Res.string.st3_curator_title)) {
        if (status == null) {
            state.loadError?.let { AdminValueRow(stringResource(Res.string.st3_curator_title), noticeText(it), valueColor = Theme[colors][danger]) }
                ?: AdminValueRow(stringResource(Res.string.st3_curator_title), stringResource(Res.string.sessions_loading))
            return@Section
        }
        AdminValueRow(curatorStateLine(status, state.run?.running == true), curatorScheduleLine(status))
        Divider()
        val pauseTitle = stringResource(Res.string.st3_curator_pause)
        val pauseAsk = AdminAsk(pauseTitle, stringResource(Res.string.st3_curator_pause_ask), stringResource(Res.string.st3_curator_pause_confirm)) { model.setPaused(true) }
        val resumeAsk = AdminAsk(stringResource(Res.string.st3_curator_resume), stringResource(Res.string.st3_curator_resume_ask), stringResource(Res.string.st3_curator_resume_confirm)) { model.setPaused(false) }
        SwitchRow(
            pauseTitle,
            stringResource(Res.string.st3_curator_pause_detail),
            checked = status.paused,
            onCheckedChange = { on -> confirm.ask(if (on) pauseAsk else resumeAsk) },
            enabled = status.enabled && busy == null,
        )
        state.consolidate?.let { merging ->
            Divider()
            val mergeOn = AdminAsk(stringResource(Res.string.st3_curator_merge), stringResource(Res.string.st3_curator_merge_on_ask), stringResource(Res.string.st3_curator_merge_on_confirm)) { model.setConsolidate(true) }
            val mergeOff = AdminAsk(stringResource(Res.string.st3_curator_merge), stringResource(Res.string.st3_curator_merge_off_ask), stringResource(Res.string.st3_curator_merge_off_confirm)) { model.setConsolidate(false) }
            SwitchRow(
                stringResource(Res.string.st3_curator_merge),
                stringResource(Res.string.st3_curator_merge_detail),
                checked = merging,
                onCheckedChange = { on -> confirm.ask(if (on) mergeOn else mergeOff) },
                enabled = busy == null,
            )
        }
        Divider()
        val running = state.run?.running == true
        val runAsk = AdminAsk(
            stringResource(Res.string.st3_curator_run),
            stringResource(if (state.consolidate == true) Res.string.st3_curator_run_ask_merge else Res.string.st3_curator_run_ask),
            stringResource(Res.string.st3_curator_run_confirm),
        ) { model.runNow() }
        AdminButtons {
            Button(
                stringResource(if (running) Res.string.st3_curator_running else Res.string.st3_curator_run),
                onClick = { confirm.ask(runAsk) },
                size = ButtonSize.Small,
                variant = ButtonVariant.Secondary,
                leadingIcon = Lucide.Play,
                loading = running || busy == "run",
                enabled = status.enabled && !running && busy == null,
            )
        }
        state.run?.lines?.takeIf { it.isNotEmpty() }?.let { AdminOutput(it) }
        notice?.let { Box(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp)) { AdminNoticeLine(it) } }
    }
    AdminConfirmDialog(confirm)
}

@Composable
private fun curatorStateLine(status: CuratorStatus, running: Boolean): String = when {
    running -> stringResource(Res.string.st3_curator_state_running)
    status.state == CuratorState.Off -> stringResource(Res.string.st3_curator_state_off)
    status.state == CuratorState.Paused -> stringResource(Res.string.st3_curator_state_paused)
    else -> stringResource(Res.string.st3_curator_state_active)
}

@Composable
private fun curatorScheduleLine(status: CuratorStatus): String {
    val parts = mutableListOf<String>()
    status.intervalHours?.let { h ->
        parts += if (h >= 24 && h % 24.0 == 0.0) pluralStringResource(Res.plurals.st3_curator_every_days, (h / 24).toInt(), (h / 24).toInt())
        else pluralStringResource(Res.plurals.st3_curator_every_hours, h.toInt(), h.toInt())
    }
    parts += status.lastRunEpochSeconds?.let { stringResource(Res.string.st3_curator_last_run, relativeTime(it)) }
        ?: if (status.lastRunAt == null) stringResource(Res.string.st3_curator_never_run) else stringResource(Res.string.st3_curator_last_run, status.lastRunAt!!)
    status.staleAfterDays?.let { parts += pluralStringResource(Res.plurals.st3_curator_stale_after, it, it) }
    status.archiveAfterDays?.let { parts += pluralStringResource(Res.plurals.st3_curator_archive_after, it, it) }
    status.minIdleHours?.let { parts += stringResource(Res.string.st3_curator_idle, formatHours(it)) }
    return parts.joinToString(" · ")
}

private fun formatHours(h: Double): String = if (h % 1.0 == 0.0) h.toInt().toString() else ((h * 10).toInt() / 10.0).toString()

/** The pages this area opens over Capabilities; each closes with Back. */
@Composable
fun SkillToolsOverlays(pages: SkillToolsPages, gateway: SavedGateway, profile: String?, onSkillsChanged: () -> Unit, onToolsetsChanged: () -> Unit) {
    if (pages.teach) Overlay(onBack = { pages.teach = false }) { TeachSkillPage(gateway, profile, onBack = { pages.teach = false }, onSaved = onSkillsChanged) }
    if (pages.bundles) Overlay(onBack = { pages.bundles = false }) { BundlesPage(gateway, profile, onBack = { pages.bundles = false }) }
    pages.toolset?.let { t -> Overlay(onBack = { pages.toolset = null }) { ToolsetSetupPage(gateway, profile, t, onBack = { pages.toolset = null }, onChanged = onToolsetsChanged) } }
}

/** A page drawn over the one beneath, taking its taps and Back. */
@Composable
internal fun Overlay(onBack: () -> Unit, content: @Composable () -> Unit) {
    PlatformBackHandler(enabled = true, onBack = onBack)
    Box(Modifier.fillMaxSize().background(Theme[colors][background]).pointerInput(Unit) { detectTapGestures { } }) { content() }
}

/** A string with placeholders, read in composition, filled later in a click handler. */
fun interface St3Words {
    fun of(vararg args: String): String
}

@Composable
internal fun st3Words(res: org.jetbrains.compose.resources.StringResource, count: Int): St3Words {
    val raw = stringResource(res, *Array(count) { "\u0000$it\u0000" })
    return St3Words { args -> args.foldIndexed(raw) { i, acc, a -> acc.replace("\u0000$i\u0000", a) } }
}
