package dev.hermeskotlin.ui.luna

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Alignment
import androidx.compose.ui.use
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.inbox.InboxLayout
import dev.hermeskotlin.core.proactive.ProactiveBrief
import dev.hermeskotlin.core.proactive.ProactiveBriefItem
import dev.hermeskotlin.core.proactive.ProactiveBriefJob
import dev.hermeskotlin.core.proactive.ProactiveBriefPlan
import dev.hermeskotlin.core.proactive.ProactiveBriefSection
import dev.hermeskotlin.core.rooms.Room
import dev.hermeskotlin.core.rooms.RoomPendingAction
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.bots.BotFaces
import dev.hermeskotlin.ui.bots.BotsRoster
import dev.hermeskotlin.ui.bots.LocalBotFaces
import dev.hermeskotlin.ui.inbox.InboxUiState
import dev.hermeskotlin.ui.inbox.InboxView
import dev.hermeskotlin.ui.inbox.LunaNeedsYouItem
import dev.hermeskotlin.ui.preview.BotSamples
import dev.hermeskotlin.ui.preview.InboxSamples
import dev.hermeskotlin.ui.preview.PageSamples
import dev.hermeskotlin.ui.preview.PreviewInboxActions
import dev.hermeskotlin.ui.proactive.BriefStateView
import dev.hermeskotlin.ui.proactive.BriefTabState
import dev.hermeskotlin.ui.proactive.TodayComingUp
import dev.hermeskotlin.ui.proactive.TodayOverviewView
import dev.hermeskotlin.ui.proactive.TodayHeader
import dev.hermeskotlin.ui.rooms.RoomActions
import dev.hermeskotlin.ui.rooms.RoomView
import dev.hermeskotlin.ui.sessions.CronAdvancedForm
import dev.hermeskotlin.ui.sessions.JobEditorPage
import dev.hermeskotlin.ui.sessions.PreviewBotActions
import dev.hermeskotlin.ui.sessions.ScheduledActions
import dev.hermeskotlin.ui.sessions.ScheduledView
import dev.hermeskotlin.ui.sessions.SidebarFrame
import dev.hermeskotlin.ui.shell.LunaDockPlace
import dev.hermeskotlin.ui.shell.LunaDockReserve
import dev.hermeskotlin.ui.shell.LunaHomeDock
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Part I of Luna's second phase drawn to `shared/ui/build/magpie-snapshots/luna-i-*.png` at 360×880 (2x) in Night and
 * Dawn, to hold against the mockup's Inbox and Today phones: the Inbox busy (Needs you over the day's reports, and the
 * folders) and empty, Today busy and on first run (and at 130 % text), Scheduled's list and its editor, the bots and a room.
 */
class LunaTodaySnapshotsTest {

    private fun snapshot(
        name: String,
        scheme: ColorScheme,
        widthDp: Int = 360,
        heightDp: Int = 880,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        val sceneThread = SceneThread()
        ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale, fontScale), coroutineContext = sceneThread + handler) {
            hermesTheme(AccentPalette.Gold, HermesLook.Default)(scheme) {
                CompositionLocalProvider(
                    LocalLunaMotion provides false,
                    LocalAccentPalette provides AccentPalette.Gold,
                    LocalDesktopLayout provides false,
                ) {
                    SkyBackground(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            // The phone's status bar.
                            Spacer(Modifier.height(28.dp))
                            content()
                        }
                    }
                }
            }
        }.use { scene ->
            var image = sceneThread.render(scene, 0)
            for (frame in 1..10) {
                Thread.sleep(60)
                image = sceneThread.render(scene, frame * 100_000_000L)
            }
            out.writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
        }
        errors.firstOrNull { "during measure layout" !in it.message.orEmpty() }?.let { throw it }
        assertTrue(out.length() > 1000, "nothing drawn to $out")
        return out
    }

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)

    @Composable
    private fun DockedFeed(place: LunaDockPlace, unread: Boolean = false, content: @Composable () -> Unit) {
        SidebarFrame { footer ->
            Box(Modifier.fillMaxSize().padding(bottom = LunaDockReserve)) {
                Column(Modifier.fillMaxSize()) { content() }
            }
            LunaHomeDock(place, unread, {}, {}, {}, footer.align(Alignment.BottomCenter))
        }
    }

    private val needs = listOf(
        LunaNeedsYouItem("r1", "Fix the pendant link", "s1", null, approval = true, command = "git push origin main"),
    )

    @Test
    fun theInboxBusyAndEmpty() {
        val list = InboxSamples.folders().let { it.copy(groups = it.groups.copy(layout = InboxLayout.List)) }
        for ((mode, scheme) in modes) {
            snapshot("luna-i-inbox-$mode", scheme) {
                DockedFeed(LunaDockPlace.Inbox, unread = true) {
                    InboxView(list, PreviewInboxActions, onBack = {}, onOpenSettings = {}, needs = needs)
                }
            }
            snapshot("luna-i-inbox-folders-$mode", scheme) {
                DockedFeed(LunaDockPlace.Inbox, unread = true) {
                    InboxView(InboxSamples.folders(), PreviewInboxActions, onBack = {}, onOpenSettings = {}, needs = emptyList())
                }
            }
            snapshot("luna-i-inbox-empty-$mode", scheme) {
                DockedFeed(LunaDockPlace.Inbox) {
                    InboxView(InboxUiState(loading = false), PreviewInboxActions, onBack = {}, onOpenSettings = {}, needs = emptyList())
                }
            }
            snapshot("luna-i-inbox-loading-$mode", scheme) {
                DockedFeed(LunaDockPlace.Inbox) {
                    InboxView(InboxUiState(loading = true), PreviewInboxActions, onBack = {}, onOpenSettings = {}, needs = emptyList())
                }
            }
        }
    }

    private val now = System.currentTimeMillis() / 1000.0

    private val brief = ProactiveBrief(
        greeting = "Good morning",
        headline = "Three meetings, then rain after 4 pm",
        summary = "A full morning and a calm afternoon. The parcel comes between 1 and 3.",
        sections = listOf(
            ProactiveBriefSection(
                "today", "Today",
                listOf(
                    ProactiveBriefItem("Design review", detail = "The first of three meetings", time = "10:00", kind = "schedule"),
                    ProactiveBriefItem("Rain after 4 pm", detail = "Take an umbrella for the walk home", kind = "change"),
                    ProactiveBriefItem("A parcel arrives", detail = "Between 1 and 3 pm", time = "13:00"),
                ),
            ),
            ProactiveBriefSection(
                "suggestions", "Suggestions",
                listOf(ProactiveBriefItem("Book the dentist", detail = "It has been eight months", action = "Find a slot next week")),
            ),
        ),
        at = now - 3 * 3600,
    )

    private val briefJob = CronJob("brief", name = ProactiveBriefJob.NAME, scheduleDisplay = "0 7 * * *")

    @Composable
    private fun Today(state: BriefTabState, comingUp: List<TodayComingUp>) {
        DockedFeed(LunaDockPlace.Today) {
            TodayHeader(onBack = {})
            TodayOverviewView(
                moon = MoonPhase.ofAge(10.5),
                comingUp = comingUp,
                onOpen = {},
                brief = {
                    BriefStateView(
                        state, ProactiveBriefPlan(), problem = null, onPlan = {}, onCreate = {}, onRetry = {}, onRefresh = {},
                        onDoIt = { _, _ -> }, onDiscuss = { _, _ -> }, onReadAll = {},
                    )
                },
            )
        }
    }

    @Test
    fun todayBusyAndOnFirstRun() {
        val comingUp = listOf(TodayComingUp("wrap", "Evening wrap-up", now + 4 * 3600, "every day"))
        for ((mode, scheme) in modes) {
            snapshot("luna-i-today-$mode", scheme, heightDp = 1500) { Today(BriefTabState.Ready(briefJob, brief), comingUp) }
            snapshot("luna-i-today-top-$mode", scheme) { Today(BriefTabState.Ready(briefJob, brief), comingUp) }
            snapshot("luna-i-today-first-run-$mode", scheme) { Today(BriefTabState.NoJob, emptyList()) }
        }
        snapshot("luna-i-today-text130-night", MoonlightNight, fontScale = 1.3f) { Today(BriefTabState.Ready(briefJob, brief), comingUp) }
    }

    private object Actions : ScheduledActions {
        override fun refresh() = Unit
        override fun newJob() = Unit
        override fun openJob(jobId: String) = Unit
        override fun closeJob() = Unit
        override fun editJob() = Unit
        override fun runNow() = Unit
        override fun togglePaused() = Unit
        override fun askDelete() = Unit
        override fun cancelDelete() = Unit
        override fun deleteJob() = Unit
    }

    @Test
    fun scheduledAndItsEditor() {
        for ((mode, scheme) in modes) {
            snapshot("luna-i-scheduled-$mode", scheme) {
                ScheduledView(PageSamples.scheduled(open = false), Actions, selectedId = null, onBack = {}, onOpenRun = {})
            }
            snapshot("luna-i-scheduled-text130-$mode", scheme, fontScale = 1.3f) {
                ScheduledView(PageSamples.scheduled(open = false), Actions, selectedId = null, onBack = {}, onOpenRun = {})
            }
            snapshot("luna-i-scheduled-job-$mode", scheme) {
                ScheduledView(PageSamples.scheduled(open = true), Actions, selectedId = null, onBack = {}, onOpenRun = {})
            }
            snapshot("luna-i-job-editor-$mode", scheme, heightDp = 1600) {
                JobEditorPage(
                    PageSamples.jobEditor,
                    prompt = remember { TextFieldState(PageSamples.JOB_PROMPT) },
                    schedule = remember { TextFieldState(PageSamples.JOB_SCHEDULE) },
                    name = remember { TextFieldState(PageSamples.JOB_NAME) },
                    deliveryTargets = PageSamples.deliveryTargets,
                    onSetDeliver = {},
                    onPickModel = {},
                    onClearModel = {},
                    onSave = {},
                    onClose = {},
                    advanced = remember { CronAdvancedForm().apply { expanded = true } },
                )
            }
        }
    }

    private class Rooms : RoomActions {
        override val composer = TextFieldState()
        override fun send() = Unit
        override fun stop() = Unit
        override fun loadEarlier() = Unit
        override fun approve(action: RoomPendingAction, choice: String) = Unit
        override fun retry(action: RoomPendingAction) = Unit
        override fun renameRoom(room: Room, name: String) = Unit
        override fun deleteRoom(room: Room) = Unit
        override fun dismissRoomNotice() = Unit
    }

    @Test
    fun botsAndARoom() {
        for ((mode, scheme) in modes) {
            snapshot("luna-i-bots-$mode", scheme) {
                BotsRoster(
                    state = BotSamples.roster,
                    avatars = emptyMap(),
                    selectedId = null,
                    selectedRunning = false,
                    nowSeconds = BotSamples.now,
                    actions = PreviewBotActions,
                    onRetry = {},
                    onDismissNotice = {},
                    needsYou = BotSamples.needsYou,
                    rooms = BotSamples.rooms,
                    roomsAvailable = true,
                )
            }
            snapshot("luna-i-room-$mode", scheme) {
                val faces = remember { BotFaces(BotSamples.roster.all) }
                CompositionLocalProvider(LocalBotFaces provides faces) {
                    RoomView(BotSamples.openRoom, remember { Rooms() }, faces, onOpenSidebar = {}, onBack = {})
                }
            }
        }
    }
}
