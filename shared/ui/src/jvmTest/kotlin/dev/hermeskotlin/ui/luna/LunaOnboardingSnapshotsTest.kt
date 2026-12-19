package dev.hermeskotlin.ui.luna

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.gateway.GatewayStatus
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.LanGateway
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.connect.AccessToken
import dev.hermeskotlin.ui.connect.ClientCert
import dev.hermeskotlin.ui.connect.ConnectSetupHelpers
import dev.hermeskotlin.ui.connect.ConnectUiState
import dev.hermeskotlin.ui.connect.ConnectView
import dev.hermeskotlin.ui.connect.LanSearchUi
import dev.hermeskotlin.ui.connect.LunaTryView
import dev.hermeskotlin.ui.connect.LunaWelcomeView
import dev.hermeskotlin.ui.signin.SignInMethods
import dev.hermeskotlin.ui.signin.SignInUiState
import dev.hermeskotlin.ui.signin.SignInView
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.storage.KeyValueStore
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import dev.hermeskotlin.core.backup.GatewayBackupEntry
import dev.hermeskotlin.core.backup.GatewaysSection
import dev.hermeskotlin.core.backup.SettingsSection
import dev.hermeskotlin.core.backup.RestoreSummary
import dev.hermeskotlin.core.files.FolderEntry
import dev.hermeskotlin.core.gateway.GatewayList
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.update.AppUpdate
import dev.hermeskotlin.ui.GatewayChoices
import dev.hermeskotlin.ui.backup.BackupFields
import dev.hermeskotlin.ui.backup.BackupPageActions
import dev.hermeskotlin.ui.backup.BackupPageView
import dev.hermeskotlin.ui.backup.BackupStep
import dev.hermeskotlin.ui.backup.BackupTarget
import dev.hermeskotlin.ui.files.FilesEntryCard
import dev.hermeskotlin.ui.files.FilesPageFrame
import dev.hermeskotlin.ui.files.FilesToolbar
import dev.hermeskotlin.ui.gateways.GatewaysSheetList
import dev.hermeskotlin.ui.sessions.SubpageHeader
import dev.hermeskotlin.ui.terminal.TerminalStartPage
import dev.hermeskotlin.ui.terminal.TerminalStarts
import dev.hermeskotlin.ui.update.LocalUpdateOffer
import dev.hermeskotlin.ui.update.UpdateBanner
import dev.hermeskotlin.ui.update.UpdateOffer

/**
 * Part O of Luna's screens drawn to `shared/ui/build/magpie-snapshots/luna-onb-*.png` at 360×880 (2x) in Night and
 * Dawn: the first run (welcome, Connect, sign-in, say hello), Connect with an error and while adding a gateway,
 * sign-in, the gateway switcher, files, terminal, backup and the update card. Invented data only.
 */
class LunaOnboardingSnapshotsTest {

    internal fun snapshot(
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
                CompositionLocalProvider(LocalLunaMotion provides false, LocalAccentPalette provides AccentPalette.Gold) {
                    SkyBackground(Modifier.fillMaxSize()) { content() }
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

    /** Connect's client-certificate picker reads the app's store on the desktop. */
    private fun withStore(block: () -> Unit) {
        startKoin { modules(module { single<KeyValueStore> { InMemoryKeyValueStore() } }) }
        try { block() } finally { stopKoin() }
    }

    private val url = GatewayUrl.parseOrNull("http://hermes.example:9119")!!

    private fun access() = AccessToken(TextFieldState(), TextFieldState(), saved = false, onForget = {})

    private fun cert() = ClientCert(null, onPick = {}, onClear = {})

    @Composable
    private fun Connect(state: ConnectUiState, address: String = "", firstRun: Boolean = true, adding: Boolean = false, lan: LanSearchUi = LanSearchUi.Idle) {
        ConnectView(
            url = TextFieldState(address),
            state = state,
            access = access(),
            cert = cert(),
            onTest = {},
            onContinue = {},
            onCancel = if (adding) ({}) else null,
            onImportBackup = if (adding) null else ({}),
            setup = { ConnectSetupHelpers(null, lan, onScanned = {}, onSearch = {}, onPick = {}, scanner = { null }) },
            firstRun = firstRun,
        )
    }

    @Test
    fun theFirstRun() = withStore {
        for ((mode, scheme) in modes) {
            snapshot("luna-onb-1-welcome-$mode", scheme) { LunaWelcomeView(onStart = {}, onRestore = {}) }
            snapshot("luna-onb-2-connect-$mode", scheme) { Connect(ConnectUiState()) }
            snapshot("luna-onb-3-signin-$mode", scheme) {
                SignInView(
                    host = "hermes.example",
                    notice = null,
                    state = SignInUiState(methods = SignInMethods(password = true, browser = true)),
                    username = TextFieldState("ada"),
                    password = TextFieldState("hunter22"),
                    onSignIn = {},
                    onSignInWithBrowser = {},
                    onCancelBrowser = {},
                    onChangeGateway = {},
                    firstRun = true,
                )
            }
            snapshot("luna-onb-4-try-$mode", scheme) { LunaTryView("Home", onTalk = {}, onChats = {}) }
        }
    }

    @Test
    fun connectWithAnErrorAndWhileAdding() = withStore {
        for ((mode, scheme) in modes) {
            snapshot("luna-onb-connect-error-$mode", scheme, heightDp = 1100) {
                Connect(ConnectUiState(result = ProbeResult.Unreachable(url, "Connection refused")), address = "hermes.example:9119")
            }
            snapshot("luna-onb-connect-found-$mode", scheme, heightDp = 1100) {
                val status = GatewayStatus(version = "0.31.2", authRequired = true, gatewayRunning = true, authProviders = listOf("basic"))
                Connect(
                    ConnectUiState(result = ProbeResult.Reachable(url, status)),
                    address = "hermes.example:9119",
                    firstRun = false,
                    adding = true,
                    lan = LanSearchUi.Found(listOf(LanGateway("http://hermes.lan:9119", version = "0.31.2", authRequired = true))),
                )
            }
        }
    }

    @Test
    fun signInAgainWithANotice() {
        for ((mode, scheme) in modes) {
            snapshot("luna-onb-signin-again-$mode", scheme) {
                SignInView(
                    host = "hermes.example",
                    notice = "Your session ended. Sign in again to go on.",
                    state = SignInUiState(methods = SignInMethods(password = true)),
                    username = TextFieldState(),
                    password = TextFieldState(),
                    onSignIn = {},
                    onSignInWithBrowser = {},
                    onCancelBrowser = {},
                    onChangeGateway = {},
                )
            }
        }
    }

    @Test
    fun theGatewaySwitcher() {
        val home = SavedGateway("http://hermes.example:9119", name = "Home")
        val office = SavedGateway("https://office.example", name = "Office")
        val spare = SavedGateway("http://10.0.0.7:9119")
        val choices = GatewayChoices(
            GatewayList(listOf(home, office, spare), currentUrl = home.url, primaryUrl = home.url),
            signedIn = setOf(home.url, office.url),
        )
        for ((mode, scheme) in modes) {
            snapshot("luna-onb-gateways-$mode", scheme) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Surface(Modifier.padding(8.dp).fillMaxWidth(), elevated = true) {
                        Column(Modifier.padding(vertical = 16.dp)) {
                            SheetHeader("Gateways", "Switch between the Hermes gateways saved here.")
                            GatewaysSheetList(
                                choices, activeUrl = home.url, connectedAt = "http://hermes.example:9119",
                                onSwitch = {}, onSetPrimary = {}, onRename = {}, onRemove = {}, onClientCert = {}, onSameMachine = {}, onLocalUrl = {},
                            )
                            SheetAction("Add a gateway", Lucide.Plus, onClick = {})
                        }
                    }
                }
            }
        }
    }

    @Test
    fun filesTerminalBackupAndUpdate() {
        val entries = listOf(
            FolderEntry("notes", "~/notes", dir = true),
            FolderEntry("projects", "~/projects", dir = true),
            FolderEntry("recipes", "~/recipes", dir = true),
            FolderEntry("garden-plan.md", "~/garden-plan.md", dir = false),
            FolderEntry("invoice-0042.pdf", "~/invoice-0042.pdf", dir = false),
            FolderEntry("trip-photos.zip", "~/trip-photos.zip", dir = false),
        )
        for ((mode, scheme) in modes) {
            snapshot("luna-onb-files-$mode", scheme) {
                FilesPageFrame {
                    SubpageHeader("Files", onBack = {}, subtitle = "~/")
                    FilesToolbar(idle = true, onUpload = {}, onNewFolder = {})
                    FilesEntryCard(entries, enabled = true, canMove = true, onOpen = {}, onRename = {}, onMove = {}, onDelete = {})
                }
            }
            snapshot("luna-onb-terminal-$mode", scheme) {
                FilesPageFrame {
                    SubpageHeader("Terminal", onBack = {}, subtitle = "default")
                    TerminalStartPage(TerminalStarts(hostAllowed = true, onHostAllowed = {}, onTui = {}, onShell = {}, onTmux = {}))
                }
            }
            snapshot("luna-onb-terminal-narrow-$mode", scheme, widthDp = 300, heightDp = 650, fontScale = 1.3f) {
                FilesPageFrame {
                    SubpageHeader("Terminal", onBack = {}, subtitle = "default")
                    TerminalStartPage(TerminalStarts(hostAllowed = false, onHostAllowed = {}, onTui = {}, onShell = {}, onTmux = {}))
                }
            }
            snapshot("luna-onb-backup-$mode", scheme) {
                BackupPageView(
                    BackupStep.Gateway(
                        listOf(
                            GatewayBackupEntry("a.json", "~/backups/a.json", 48_200, 1_765_900_000.0),
                            GatewayBackupEntry("b.json", "~/backups/b.json", 46_900, 1_765_300_000.0),
                        ),
                    ),
                    BackupFields(),
                    BackupPageActions(),
                )
            }
            snapshot("luna-onb-backup-export-$mode", scheme) {
                BackupPageView(
                    BackupStep.Export(BackupTarget.File, listOf(SettingsSection.ID, GatewaysSection.ID), setOf(SettingsSection.ID, GatewaysSection.ID)),
                    BackupFields(),
                    BackupPageActions(),
                )
            }
            snapshot("luna-onb-backup-restored-$mode", scheme, widthDp = 300, heightDp = 560, fontScale = 1.3f) {
                BackupPageView(
                    BackupStep.Summary(RestoreSummary(mapOf(SettingsSection.ID to 3, GatewaysSection.ID to 1))),
                    BackupFields(),
                    BackupPageActions(),
                    canUndo = true,
                )
            }
            snapshot("luna-onb-update-$mode", scheme, heightDp = 300) {
                CompositionLocalProvider(LocalUpdateOffer provides UpdateOffer(AppUpdate("2.4.0", "https://example.invalid/releases/tag/v2.4.0", "https://example.invalid/app.apk")) {}) {
                    Box(Modifier.padding(12.dp)) { UpdateBanner() }
                }
            }
        }
    }
}
