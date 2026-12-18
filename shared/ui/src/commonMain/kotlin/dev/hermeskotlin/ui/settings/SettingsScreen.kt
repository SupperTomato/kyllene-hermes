package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.ui.approvals3.rememberApprovals3Danger
import dev.hermeskotlin.ui.approvals3.Approvals3SettingsEntry
import dev.hermeskotlin.ui.approvals3.Approvals3SettingsOverlay
import dev.hermeskotlin.designsystem.components.Tooltip
import dev.hermeskotlin.designsystem.components.handCursor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalWindowInfo
import com.composables.icons.lucide.Monitor
import kotlinx.coroutines.launch
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.hermeskotlin.designsystem.accent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.BellRing
import com.composables.icons.lucide.PanelLeft
import com.composables.icons.lucide.PanelTop
import com.composables.icons.lucide.Vibrate
import com.composables.icons.lucide.ArrowLeftRight
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Cat
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.CloudDownload
import com.composables.icons.lucide.CloudUpload
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Undo2
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Languages
import androidx.compose.runtime.saveable.rememberSaveable
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.MenuAction
import dev.hermeskotlin.ui.gateways.ClientCertDialog
import dev.hermeskotlin.ui.gateways.RemoveGatewayDialog
import dev.hermeskotlin.ui.gateways.RenameGatewayDialog
import dev.hermeskotlin.ui.gateways.savedLabel
import dev.hermeskotlin.ui.LanguagePageReturn
import dev.hermeskotlin.ui.rememberLanguageChoice
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Phone
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Watch
import com.composables.icons.lucide.WrapText
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.rememberHoverIndication
import dev.hermeskotlin.core.gateway.HermesVersion
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.backup.TurnBackOn
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.plugins.NextPromptApi
import dev.hermeskotlin.core.push.PushStatus
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.CallTarget
import dev.hermeskotlin.core.settings.RunningSend
import dev.hermeskotlin.core.settings.TextSize
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.core.settings.DictationEngine
import dev.hermeskotlin.core.settings.WallpaperStrength
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.core.voice.DictationLanguage
import dev.hermeskotlin.core.voice.DictationLanguages
import dev.hermeskotlin.core.voice.dictationLanguageFor
import com.composables.icons.lucide.ChevronDown
import dev.hermeskotlin.designsystem.components.VerticalScrollbar
import androidx.compose.foundation.layout.fillMaxHeight
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.Surface
import dev.hermeskotlin.designsystem.components.Switch
import dev.hermeskotlin.designsystem.components.halo
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.inverse
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.onInverse
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.radiusSmall
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textMuted
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.backup.BackupPages
import dev.hermeskotlin.ui.backup.BackupStep
import dev.hermeskotlin.ui.backup.BackupTarget
import dev.hermeskotlin.ui.backup.BackupViewModel
import dev.hermeskotlin.ui.backup.rememberBackupFilePicker
import dev.hermeskotlin.ui.backup.turnedBackOn
import dev.hermeskotlin.ui.bots.BotFaces
import dev.hermeskotlin.ui.bots.BotAvatar
import dev.hermeskotlin.ui.LocalAppVersion
import dev.hermeskotlin.ui.admin.GatewayAdminOverlays
import dev.hermeskotlin.ui.admin.GatewayAdminSettingsRows
import dev.hermeskotlin.ui.admin.rememberGatewayAdminPages
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.hasVoice
import dev.hermeskotlin.ui.windowControlsHeight
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.macKeys
import dev.hermeskotlin.ui.systemTraySupported
import dev.hermeskotlin.ui.PageRowHeight
import dev.hermeskotlin.ui.keysLabel
import dev.hermeskotlin.ui.QuickEntryHotkey
import dev.hermeskotlin.ui.Shortcut
import dev.hermeskotlin.ui.zoomAfter
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.Keyboard
import dev.hermeskotlin.ui.chat.AppMark
import dev.hermeskotlin.ui.chat.label
import dev.hermeskotlin.ui.chat.summary
import dev.hermeskotlin.core.gateway.CheckStage
import dev.hermeskotlin.core.gateway.StageResult
import dev.hermeskotlin.ui.connect.ConnectionChecklist
import dev.hermeskotlin.ui.sessions.SubpageHeader
import dev.hermeskotlin.ui.sessions.navIcon
import dev.hermeskotlin.ui.sessions.navLabel
import dev.hermeskotlin.ui.SidebarPage
import dev.hermeskotlin.core.bots.SidebarMode
import com.composables.icons.lucide.LayoutList
import dev.hermeskotlin.ui.update.UpdateBanner
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.phone.PhoneToolsStatus.State
import dev.hermeskotlin.ui.chat.agentScreenRendererAvailable
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.input.ImeAction
import com.composables.icons.lucide.Search
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** App preferences, the signed-in account and version info, as one page over the home screen. */
@Composable
fun SettingsScreen(
    gateway: SavedGateway,
    botFaces: BotFaces = BotFaces(),
    onBack: () -> Unit,
    onSignOut: () -> Unit,
    onOpenGateways: () -> Unit,
    primary: Boolean = true,
    onSetPrimary: (SavedGateway) -> Unit = {},
    onRenameGateway: (SavedGateway, String) -> Unit = { _, _ -> },
    onSetClientCert: (SavedGateway, String?) -> Unit = { _, _ -> },
    onRemoveGateway: (SavedGateway) -> Unit = {},
    /** The profile the chats use, where Suggested replies looks for its plugin; null: the launch profile. */
    profile: String? = null,
    onRegisterVaultClose: ((() -> Unit)?) -> Unit = {},
    /** Opens a chat by id and title (an imported one, from Gateway admin); null where Settings can't. */
    onOpenSession: ((String, String?) -> Unit)? = null,
    viewModel: SettingsViewModel = koinViewModel(),
    backup: BackupViewModel = koinViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val info by viewModel.gateway.collectAsStateWithLifecycle()
    val check by viewModel.check.collectAsStateWithLifecycle()
    val push by viewModel.pushStatus.collectAsStateWithLifecycle()
    val pushTest by viewModel.pushTest.collectAsStateWithLifecycle()
    val wallpaper by viewModel.wallpaper.collectAsStateWithLifecycle()
    var wallpaperError by remember { mutableStateOf<String?>(null) }
    val chooseWallpaper = rememberWallpaperPicker(
        onPicked = {
            wallpaperError = null
            viewModel.setWallpaper(it)
        },
        onError = { wallpaperError = it },
    )
    var checkOpen by remember { mutableStateOf(false) }
    var phoneToolsOpen by remember { mutableStateOf(false) }
    var callTargetOpen by remember { mutableStateOf(false) }
    var appIconOpen by remember { mutableStateOf(false) }
    var startInstructionOpen by remember { mutableStateOf(false) }
    var sidebarPagesOpen by remember { mutableStateOf(false) }
    // Saveable, and open again after a pick redraws the screens, so a new language shows on the page it was picked on.
    var languageOpen by rememberSaveable { mutableStateOf(LanguagePageReturn.take()) }
    var connectedDevicesOpen by remember { mutableStateOf(false) }
    var creditsOpen by remember { mutableStateOf(false) }
    // Saveable (only the flag, never the form): rotation or night-mode keeps Saved logins open with the view model's form.
    var vaultOpen by rememberSaveable { mutableStateOf(false) }
    val admin = rememberGatewayAdminPages()
    // Read again when the App icon page closes, so its row names the icon just applied.
    val appIcons = key(appIconOpen) { rememberAppIcons() }
    val language = rememberLanguageChoice()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    LaunchedEffect(gateway, profile) { viewModel.bind(gateway, profile) }
    // A backup page left open for another gateway closes: its list and its upload were that gateway's.
    LaunchedEffect(gateway.url) { backup.bind(gateway.gatewayUrl) }
    val backupStep by backup.step.collectAsStateWithLifecycle()
    val backupOpen = backupStep != BackupStep.Closed
    val canUndoRestore by backup.canUndo.collectAsStateWithLifecycle()
    val importBackup = rememberBackupFilePicker(onPicked = backup::openFile, onError = backup::openFailed)
    // Notifications anywhere asked for from a restore's summary: the same question its switch asks.
    var pushAsked by remember { mutableStateOf(false) }
    PlatformBackHandler(enabled = !checkOpen && !phoneToolsOpen && !appIconOpen && !startInstructionOpen && !callTargetOpen && !languageOpen && !connectedDevicesOpen && !sidebarPagesOpen && !creditsOpen && !vaultOpen && !backupOpen && !admin.open, onBack = onBack)
    // A page opened over Settings takes the keyboard from the search, so nothing typed there lands in a hidden query.
    val focus = LocalFocusManager.current
    val pageOver = phoneToolsOpen || appIconOpen || startInstructionOpen || callTargetOpen || languageOpen || connectedDevicesOpen || sidebarPagesOpen || creditsOpen || vaultOpen || backupOpen || admin.open
    LaunchedEffect(pageOver) { if (pageOver) focus.clearFocus() }
    // Signing out and removing a gateway ask for the fingerprint or screen lock first while Confirm Allow is on (approvals3).
    val danger = rememberApprovals3Danger()
    // Which page shows; a page asked for from outside (the Inbox, a backup restore) opens straight away.
    val nav = rememberLunaSettingsNav(LunaSettingsLinks.pending ?: LunaSettingsPage.Root)
    val asked = LunaSettingsLinks.pending
    LaunchedEffect(asked) { LunaSettingsLinks.take()?.let { page -> nav.goTo(page) } }
    LunaSettingsLook(nav.target) {
    SettingsView(
        settings, info, gateway.url, viewModel::update, onBack, { danger(onSignOut) }, onOpenGateways,
        gatewayName = gateway.savedLabel(),
        gateway = gateway,
        primary = primary,
        onSetPrimary = onSetPrimary,
        onRenameGateway = onRenameGateway,
        onSetClientCert = onSetClientCert,
        onRemoveGateway = { saved -> danger { onRemoveGateway(saved) } },
        onCheckConnection = {
            checkOpen = true
            viewModel.runConnectionCheck()
        },
        push = push,
        pushAvailable = viewModel.pushAvailable,
        pushTest = pushTest,
        onPushAnywhere = viewModel::setPushAnywhere,
        onPushTest = viewModel::sendPushTest,
        onPushUpdate = viewModel::updatePushPlugin,
        wallpaper = rememberWallpaperBitmap(wallpaper),
        hasWallpaper = wallpaper != null,
        wallpaperError = wallpaperError,
        onChooseWallpaper = chooseWallpaper,
        onRemoveWallpaper = {
            wallpaperError = null
            viewModel.removeWallpaper()
        },
        onOpenPhoneTools = { phoneToolsOpen = true },
        assistantEntryChat = { AssistantEntryChatSetting(gateway, settings, viewModel, botFaces) },
        desktopAgentCards = {
            if (agentScreenRendererAvailable()) DesktopAgentCardsSetting(settings, viewModel::update)
        },
        botFaces = botFaces,
        onChooseCallTarget = { callTargetOpen = true },
        appIcon = appIcons.current,
        onOpenAppIcon = { appIconOpen = true },
        language = appLanguage(language.picked),
        onOpenLanguage = { languageOpen = true },
        onOpenStartInstruction = { startInstructionOpen = true },
        onOpenConnectedDevices = { connectedDevicesOpen = true },
        onOpenSidebarPages = { sidebarPagesOpen = true },
        onOpenCredits = { creditsOpen = true },
        onOpenVault = { vaultOpen = true },
        gatewayAdminRows = { GatewayAdminSettingsRows(admin) },
        suggestions = suggestions,
        onInstallSuggestions = viewModel::installSuggestions,
        onCheckSuggestions = viewModel::checkSuggestions,
        backup = BackupRows(
            canUndo = canUndoRestore,
            onExport = { backup.openExport(BackupTarget.File) },
            onImport = importBackup,
            onBackUpToGateway = { backup.openExport(BackupTarget.Gateway) },
            onRestoreFromGateway = backup::openGatewayList,
            onUndo = backup::undoLast,
        ),
        nav = nav,
    )
    if (callTargetOpen) CallTargetPicker(gateway, viewModel, botFaces, onDismiss = { callTargetOpen = false }) { target ->
        viewModel.update { it.copy(callTargets = it.callTargets + (gateway.url to target)) }
        callTargetOpen = false
    }
    if (startInstructionOpen) {
        StartInstructionScreen(
            text = settings.startInstruction,
            onChange = { text -> viewModel.update { it.copy(startInstruction = text) } },
            onBack = { startInstructionOpen = false },
        )
    }
    if (connectedDevicesOpen) {
        ConnectedDevicesScreen(settings, onUpdate = viewModel::update, onBack = { connectedDevicesOpen = false })
    }
    if (appIconOpen) AppIconScreen(onBack = { appIconOpen = false })
    if (sidebarPagesOpen) SidebarPagesScreen(settings, viewModel::update, onBack = { sidebarPagesOpen = false })
    Notify3SettingsOverlay(settings, viewModel::update)
    EntryAutomation3SettingsOverlay(settings, viewModel::update)
    SensitiveControlSettingsOverlay(settings, viewModel::update)
    Messages4SettingsOverlay(settings, viewModel::update)
    PhoneControl4SettingsOverlay(settings, viewModel::update)
    AntiTheftSettingsOverlay(settings, viewModel::update, onOpenPhoneTools = { phoneToolsOpen = true })
    Push4SettingsOverlay(settings, viewModel::update, gateway.gatewayUrl)
    Approvals3SettingsOverlay(settings, viewModel::update, gateway, profile)
    if (languageOpen) LanguageScreen(onBack = { languageOpen = false })
    if (creditsOpen) CreditsScreen(onBack = { creditsOpen = false })
    if (vaultOpen) VaultScreen(gateway, profile, onBack = { vaultOpen = false }, onRegisterClose = onRegisterVaultClose)
    GatewayAdminOverlays(admin, gateway, profile, onOpenSession)
    BackupPages(
        backup,
        gatewayName = gateway.savedLabel(),
        pushAvailable = viewModel.pushAvailable,
        // The summary stays open under each of these, so what's left on its list is still there afterwards.
        onTurnBackOn = { item ->
            when (item) {
                TurnBackOn.PhoneTools -> phoneToolsOpen = true
                TurnBackOn.PushAnywhere -> pushAsked = true
                TurnBackOn.LiveUpdates -> viewModel.update { it.copy(liveUpdates = true) }
            }
        },
        turnedOn = turnedBackOn(settings),
    )
    // After the backup pages, so that opened from a restore's summary it's drawn over it, and Back returns there.
    if (phoneToolsOpen) PhoneToolsScreen(onBack = { phoneToolsOpen = false })
    PluginInstallDialog(
        visible = pushAsked,
        feature = stringResource(Res.string.settings_notifications_anywhere),
        what = stringResource(if (isDesktop) Res.string.plugin_notifications_what_desktop else Res.string.plugin_notifications_what),
        onDismiss = { pushAsked = false },
    ) {
        pushAsked = false
        viewModel.setPushAnywhere(true)
    }
    ConnectionCheckSheet(
        visible = checkOpen,
        results = check.results,
        running = check.running,
        onDismiss = { checkOpen = false },
        onCheckAgain = viewModel::runConnectionCheck,
        addresses = check.addresses,
    )
    }
}

/** "Check connection": each stage on a line down the sheet, then Check again. */
@Composable
internal fun ConnectionCheckSheet(
    visible: Boolean,
    results: Map<CheckStage, StageResult>,
    running: Boolean,
    onDismiss: () -> Unit,
    onCheckAgain: () -> Unit,
    /** What each of the gateway's addresses answered on its own, home first. */
    addresses: List<AddressAnswer> = emptyList(),
) {
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Res.string.common_check_connection), style = Theme[typography][title], color = Theme[colors][text], modifier = Modifier.semantics { heading() })
                Text(stringResource(Res.string.settings_check_sheet_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            ConnectionChecklist(results, running = running, addresses = addresses)
            InversePillButton(if (running) stringResource(Res.string.common_checking) else stringResource(Res.string.common_check_again), Lucide.RefreshCw, onCheckAgain, loading = running)
        }
    }
}

/** A full-width pill in the inverse colour: the one action that ends a sheet. */
@Composable
private fun InversePillButton(text: String, icon: ImageVector, onClick: () -> Unit, loading: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val on = Theme[colors][onInverse]
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .clip(CircleShape)
            .background(Theme[colors][inverse], CircleShape)
            .handCursor(!loading)
            .clickable(interaction, rememberHoverIndication(on), enabled = !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) Spinner(Modifier.size(15.dp), color = on) else UnstyledIcon(icon, contentDescription = null, tint = on, modifier = Modifier.size(15.dp))
        Text(text, style = Theme[typography][body].copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold), color = on)
    }
}

@Composable
private fun DesktopAgentCardsSetting(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val bridge = koinInject<PhoneToolsBridge>()
    val status by bridge.status.collectAsStateWithLifecycle()
    val id = PhoneTool.ShowUi.id
    val enabled = settings.phoneTools && id in settings.phoneToolsOn
    val title = stringResource(Res.string.phone_tool_show_ui)
    val detail = stringResource(Res.string.phone_tool_show_ui_detail)
    var installAsked by remember { mutableStateOf(false) }
    PluginInstallDialog(installAsked, title, detail, onDismiss = { installAsked = false }) {
        installAsked = false
        bridge.setUp()
    }
    SwitchRow(
        title = title,
        detail = when (status.state) {
            State.NotInstalled -> stringResource(Res.string.phone_status_not_installed)
            State.Outdated -> stringResource(Res.string.phone_status_too_old)
            State.Offline -> stringResource(Res.string.phone_status_offline)
            State.Working -> stringResource(Res.string.phone_status_working)
            State.Failed -> status.detail ?: stringResource(Res.string.phone_status_refused)
            else -> detail
        },
        checked = enabled,
        onCheckedChange = { on ->
            onUpdate {
                it.copy(
                    phoneTools = on || it.phoneTools,
                    phoneToolsOn = if (on) (it.phoneToolsOn + id).distinct() else it.phoneToolsOn - id,
                )
            }
        },
        icon = Lucide.AppWindow,
    )
    if (enabled && status.state == State.NotInstalled) {
        ActionRow(stringResource(Res.string.phone_set_up), Lucide.AppWindow) { installAsked = true }
    }
    if (enabled) status.update?.let { PluginUpdateRow(it, bridge::updatePlugin) }
    Divider()
}

/** Settings' pages (LunaSettingsHost.kt), stateless so previews can draw them. */
@Composable
internal fun SettingsView(
    settings: AppSettings,
    info: GatewayInfo,
    gatewayUrl: String,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    onSignOut: () -> Unit,
    onOpenGateways: () -> Unit,
    /** What the gateway is called: its given name, else its address. */
    gatewayName: String = gatewayUrl.substringAfter("://").trimEnd('/'),
    onCheckConnection: () -> Unit = {},
    /** The gateway itself, for the card's menu. */
    gateway: SavedGateway? = null,
    primary: Boolean = true,
    onSetPrimary: (SavedGateway) -> Unit = {},
    onRenameGateway: (SavedGateway, String) -> Unit = { _, _ -> },
    onSetClientCert: (SavedGateway, String?) -> Unit = { _, _ -> },
    onRemoveGateway: (SavedGateway) -> Unit = {},
    push: PushStatus = PushStatus(),
    pushAvailable: Boolean = !isDesktop,
    pushTest: Boolean? = null,
    onPushAnywhere: (Boolean) -> Unit = {},
    onPushTest: () -> Unit = {},
    onPushUpdate: () -> Unit = {},
    /** The chat background, once decoded. */
    wallpaper: ImageBitmap? = null,
    hasWallpaper: Boolean = wallpaper != null,
    wallpaperError: String? = null,
    onChooseWallpaper: () -> Unit = {},
    onRemoveWallpaper: () -> Unit = {},
    onOpenPhoneTools: () -> Unit = {},
    desktopAgentCards: @Composable () -> Unit = {},
    /** The Digital assistant chat row, with its picker (AssistantEntrySettings.kt); phone only. */
    assistantEntryChat: @Composable () -> Unit = {},
    quickEntryAvailable: Boolean = !macKeys,
    trayAvailable: Boolean = systemTraySupported,
    botFaces: BotFaces = BotFaces(),
    onChooseCallTarget: () -> Unit = {},
    appIcon: AppIcon = AppIcon.Blue,
    onOpenAppIcon: () -> Unit = {},
    /** The language picked in Settings › Language; null for System default. */
    language: AppLanguage? = null,
    onOpenLanguage: () -> Unit = {},
    onOpenStartInstruction: () -> Unit = {},
    onOpenConnectedDevices: () -> Unit = {},
    onOpenSidebarPages: () -> Unit = {},
    onOpenCredits: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    /** Gateway admin and the diagnostics log, under Account. */
    gatewayAdminRows: @Composable () -> Unit = {},
    /** Where the Next Prompt plugin behind Suggested replies stands on the gateway. */
    suggestions: SuggestionsPlugin = SuggestionsPlugin.Checking,
    onInstallSuggestions: () -> Unit = {},
    onCheckSuggestions: () -> Unit = {},
    backup: BackupRows = BackupRows(),
    /** The page it opens on (tests and previews open one straight away). */
    startPage: LunaSettingsPage = LunaSettingsPage.Root,
    /** Which page shows; [SettingsScreen] keeps it, so the pages it draws over Settings can reach it. */
    nav: LunaSettingsNav = rememberLunaSettingsNav(startPage),
) {
    val deps = LunaSettingsDeps(
        settings = settings,
        info = info,
        gatewayUrl = gatewayUrl,
        onUpdate = onUpdate,
        onSignOut = onSignOut,
        onOpenGateways = onOpenGateways,
        gatewayName = gatewayName,
        onCheckConnection = onCheckConnection,
        gateway = gateway,
        primary = primary,
        onSetPrimary = onSetPrimary,
        onRenameGateway = onRenameGateway,
        onSetClientCert = onSetClientCert,
        onRemoveGateway = onRemoveGateway,
        push = push,
        pushAvailable = pushAvailable,
        pushTest = pushTest,
        onPushAnywhere = onPushAnywhere,
        onPushTest = onPushTest,
        onPushUpdate = onPushUpdate,
        wallpaper = wallpaper,
        hasWallpaper = hasWallpaper,
        wallpaperError = wallpaperError,
        onChooseWallpaper = onChooseWallpaper,
        onRemoveWallpaper = onRemoveWallpaper,
        onOpenPhoneTools = onOpenPhoneTools,
        desktopAgentCards = desktopAgentCards,
        assistantEntryChat = assistantEntryChat,
        quickEntryAvailable = quickEntryAvailable,
        trayAvailable = trayAvailable,
        botFaces = botFaces,
        onChooseCallTarget = onChooseCallTarget,
        appIcon = appIcon,
        onOpenAppIcon = onOpenAppIcon,
        language = language,
        onOpenLanguage = onOpenLanguage,
        onOpenStartInstruction = onOpenStartInstruction,
        onOpenConnectedDevices = onOpenConnectedDevices,
        onOpenSidebarPages = onOpenSidebarPages,
        onOpenCredits = onOpenCredits,
        onOpenVault = onOpenVault,
        gatewayAdminRows = gatewayAdminRows,
        suggestions = suggestions,
        onInstallSuggestions = onInstallSuggestions,
        onCheckSuggestions = onCheckSuggestions,
        backup = backup,
    )
    LunaSettingsHost(deps, nav, onBack)
}

/** What Settings › Backup's rows do, and whether there's a restore to take back. */
internal class BackupRows(
    val canUndo: Boolean = false,
    val onExport: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onBackUpToGateway: () -> Unit = {},
    val onRestoreFromGateway: () -> Unit = {},
    val onUndo: () -> Unit = {},
)

/** The Luna community server; the invite never expires. */
internal const val DISCORD_INVITE = "https://discord.gg/wCtyvQ3KcM"

/** The sidebar page each side of the Chats / Bots switch is, for its name and icon. */
internal val SidebarMode.page: SidebarPage
    get() = when (this) {
        SidebarMode.Chats -> SidebarPage.Chats
        SidebarMode.Bots -> SidebarPage.Bots
    }

/** The Phone tools row's line: off, or how many tools the agent may use. */
@Composable
internal fun phoneToolsSummary(settings: AppSettings): String {
    val count = settings.enabledPhoneTools().size
    return when {
        !settings.phoneTools -> stringResource(Res.string.settings_phone_tools_off)
        count == 0 -> stringResource(Res.string.settings_phone_tools_none_on)
        else -> pluralStringResource(Res.plurals.settings_phone_tools_count, count, count)
    }
}

/**
 * Which line Suggested replies shows: its own description, or where the Next Prompt plugin stands. Kept apart
 * from the words so a test can check the choice without Compose.
 */
internal sealed interface SuggestionsLine {
    /** The switch is off, or there is nothing to report: the line only says what the feature does. */
    data object What : SuggestionsLine
    data object Missing : SuggestionsLine
    data object Installing : SuggestionsLine
    data object NeedsRestart : SuggestionsLine

    /** [message] is why the install failed, as the gateway said it; null when it didn't. */
    data class Failed(val message: String?) : SuggestionsLine

    /** Installed, but the gateway doesn't list it yet. */
    data object NotListed : SuggestionsLine

    /** [have] is the version on the gateway; [need] the one this Luna asks for. */
    data class Outdated(val have: String?, val need: String) : SuggestionsLine
}

/** The line Suggested replies shows, from its switch and where its plugin stands on the gateway. */
internal fun suggestionsLine(on: Boolean, plugin: SuggestionsPlugin): SuggestionsLine {
    if (!on) return SuggestionsLine.What
    return when (plugin) {
        SuggestionsPlugin.Missing -> SuggestionsLine.Missing
        SuggestionsPlugin.Installing -> SuggestionsLine.Installing
        SuggestionsPlugin.NeedsRestart -> SuggestionsLine.NeedsRestart
        is SuggestionsPlugin.Failed -> SuggestionsLine.Failed(plugin.message)
        SuggestionsPlugin.NotListed -> SuggestionsLine.NotListed
        is SuggestionsPlugin.Installed -> if (plugin.outdated) {
            SuggestionsLine.Outdated(plugin.version, NextPromptApi.PLUGIN_VERSION)
        } else {
            SuggestionsLine.What
        }
        SuggestionsPlugin.Checking, SuggestionsPlugin.Unknown -> SuggestionsLine.What
    }
}

/** [line] in the app's language. */
@Composable
internal fun suggestionsDetail(on: Boolean, plugin: SuggestionsPlugin): String =
    when (val line = suggestionsLine(on, plugin)) {
        // A click on the desktop, a tap on the phone.
        SuggestionsLine.What ->
            stringResource(if (isDesktop) Res.string.settings_suggestions_what_desktop else Res.string.settings_suggestions_what)
        SuggestionsLine.Missing -> stringResource(Res.string.settings_suggestions_missing)
        SuggestionsLine.Installing -> stringResource(Res.string.settings_suggestions_installing)
        SuggestionsLine.NeedsRestart -> stringResource(Res.string.settings_suggestions_needs_restart)
        is SuggestionsLine.Failed ->
            stringResource(Res.string.settings_suggestions_failed, line.message ?: stringResource(Res.string.app_suggestions_no_reason))
        // Installed: not under "wasn't installed", which would say both.
        SuggestionsLine.NotListed -> stringResource(Res.string.app_suggestions_not_listed)
        is SuggestionsLine.Outdated -> stringResource(Res.string.settings_suggestions_outdated, line.have.orEmpty(), line.need)
    }

/** What Notifications anywhere does, or where its setup on the gateway stands. */
@Composable
internal fun pushDetail(on: Boolean, push: PushStatus): String {
    if (!on) return stringResource(if (isDesktop) Res.string.settings_notifications_anywhere_desktop_detail else Res.string.settings_notifications_anywhere_detail)
    return when (push.state) {
        PushStatus.State.On -> push.detail ?: stringResource(Res.string.settings_push_on)
        PushStatus.State.Working -> push.detail ?: stringResource(Res.string.settings_push_working)
        PushStatus.State.NotInstalled -> stringResource(Res.string.settings_push_not_installed)
        PushStatus.State.Outdated -> push.update?.let {
            stringResource(Res.string.settings_push_outdated, it.installed, it.available)
        } ?: stringResource(Res.string.settings_push_too_old)
        PushStatus.State.Failed -> stringResource(
            Res.string.settings_push_failed,
            push.detail ?: stringResource(Res.string.settings_error_unknown),
        )
        PushStatus.State.Unknown, PushStatus.State.Off -> stringResource(Res.string.settings_push_unknown)
    }
}

/** The gateway in use and who is signed in, with Check, on top of the page. */
@Composable
internal fun AccountCard(
    gatewayName: String,
    gatewayUrl: String,
    userLabel: String?,
    onCheck: () -> Unit,
    gateway: SavedGateway? = null,
    primary: Boolean = true,
    onSetPrimary: (SavedGateway) -> Unit = {},
    onRename: (SavedGateway, String) -> Unit = { _, _ -> },
    onSetClientCert: (SavedGateway, String?) -> Unit = { _, _ -> },
    onRemove: (SavedGateway) -> Unit = {},
) {
    val shape = RoundedCornerShape(20.dp)
    var menuOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SavedGateway?>(null) }
    var certTarget by remember { mutableStateOf<SavedGateway?>(null) }
    var removeTarget by remember { mutableStateOf<SavedGateway?>(null) }
    val moreFor = stringResource(Res.string.gateways_more_for, gatewayName)
    // The address gets a line of its own under the row: beside a Check pill and a menu at 360dp there is room
    // for about 20 characters, and a host like fields.siren-smelt.ts.net has nowhere to wrap.
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Theme[colors][surface], shape)
            .border(1.dp, Theme[colors][stroke], shape),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppMark(40.dp, glow = false)
            Column(Modifier.weight(1f)) {
                Text(
                    gatewayName,
                    style = Theme[typography][body].copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    userLabel ?: stringResource(Res.string.settings_signed_in),
                    style = Theme[typography][code].copy(fontSize = 11.5.sp),
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Check and its menu share one gap; the pill's own margin beside half a 48dp touch box read as two.
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(stringResource(Res.string.common_check), Lucide.Activity, onCheck, description = stringResource(Res.string.common_check_connection))
                if (gateway != null) {
                    DropdownMenu(
                        expanded = menuOpen,
                        onExpandedChange = { menuOpen = it },
                        above = !isDesktop,
                        items = {
                            if (!primary) MenuAction(stringResource(Res.string.gateways_make_primary), Lucide.Star, onClick = { menuOpen = false; onSetPrimary(gateway) })
                            MenuAction(stringResource(Res.string.gateways_rename), Lucide.Pencil, onClick = { menuOpen = false; renameTarget = gateway })
                            if (!isDesktop || gateway.url.startsWith("https://")) MenuAction(stringResource(Res.string.gateways_client_cert), Lucide.ShieldCheck, onClick = { menuOpen = false; certTarget = gateway })
                            MenuAction(stringResource(Res.string.common_remove), Lucide.Trash2, onClick = { menuOpen = false; removeTarget = gateway })
                        },
                    ) {
                        // 30dp rather than IconButton's 48dp box: most of what read as a gap after Check, taken
                        // from the address beside it.
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).handCursor().clickable { menuOpen = true }
                                .semantics { contentDescription = moreFor },
                            contentAlignment = Alignment.Center,
                        ) {
                            UnstyledIcon(Lucide.EllipsisVertical, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        val address = gatewayUrl.substringAfter("://").trimEnd('/').takeIf { it != gatewayName.trimEnd('/') }
        if (address != null) {
            Text(
                address,
                style = Theme[typography][code].copy(fontSize = 11.5.sp),
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(start = 62.dp, end = 12.dp, top = 2.dp, bottom = 9.dp),
            )
        }
    }

    RenameGatewayDialog(renameTarget, onDismiss = { renameTarget = null }, onRename = onRename)
    RemoveGatewayDialog(removeTarget, onDismiss = { removeTarget = null }, onRemove = onRemove)
    ClientCertDialog(certTarget, onDismiss = { certTarget = null }, onSet = { g, alias -> certTarget = null; onSetClientCert(g, alias) })
}

/** A small surface-3 pill with an accent icon, drawn 32dp inside a full touch target. */
@Composable
private fun PillButton(caption: String, icon: ImageVector, onClick: () -> Unit, description: String = caption) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .heightIn(min = MinTouchTarget)
            .handCursor()
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .heightIn(min = 32.dp)
                .clip(CircleShape)
                .background(Theme[colors][surface3], CircleShape)
                .indication(interaction, rememberHoverIndication(Theme[colors][text]))
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(13.dp))
            Text(caption, style = Theme[typography][label].copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = Theme[colors][text])
        }
    }
}

/** Where each [Section] of a page starts in its scroll, for the desktop's list of sections beside the page. */
internal val LocalSectionAnchors = staticCompositionLocalOf<SnapshotStateMap<String, Int>?> { null }

/** Under this, a section's anchor is only its place in the list: it hasn't been laid out yet. */
private const val UNPLACED_SECTION = Int.MIN_VALUE / 2

/**
 * The settings search: what's typed in it, which each row checks its title and detail against. Empty, all rows
 * show.
 */
internal val LocalSettingsQuery = compositionLocalOf { "" }

/** Whether each [Section] has anything showing for the search, so the page can say when nothing matched. */
private val LocalSectionsShown = staticCompositionLocalOf<SnapshotStateMap<String, Boolean>?> { null }

/**
 * True when a row saying [texts] (its title first) is one to draw. Drawn unseen for the search, it only tells the
 * search's index (LunaSettingsSearch.kt) and draws nothing. A row a search result asked for gets a mark that scrolls
 * to it and lights it.
 */
@Composable
internal fun settingShown(vararg texts: String?): Boolean {
    if (lunaSettingRecorded(texts)) return false
    val shown = settingMatches(LocalSettingsQuery.current, *texts)
    if (shown) LunaSettingTargetMark(texts.firstOrNull())
    return shown
}

/** The same for the shared rows, which light themselves up ([lunaSettingTarget]) rather than take a mark. */
@Composable
internal fun settingRowShown(vararg texts: String?): Boolean {
    if (lunaSettingRecorded(texts)) return false
    return settingMatches(LocalSettingsQuery.current, *texts)
}

/** True when [query] is empty, or one of [texts] has it in, whatever the case and the apostrophe. */
internal fun settingMatches(query: String, vararg texts: String?): Boolean {
    // The catalogue writes ’ where a search box gets ', so both count as the same apostrophe.
    val words = query.trim().replace('’', '\'')
    return words.isEmpty() || texts.any { it?.replace('’', '\'')?.contains(words, ignoreCase = true) == true }
}

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    if (LocalLunaSettingsRecorder.current != null) {
        Column(content = content)
        return
    }
    if (LocalLunaSettingsLook.current) {
        LunaGroup(title, content = content)
        return
    }
    val anchors = LocalSectionAnchors.current
    val query = LocalSettingsQuery.current.trim()
    val searching = query.isNotEmpty()
    // Searching, a section whose name matches shows whole; any other shows only its rows that match, and none of
    // itself when none do. Its rows are still laid out then, unseen, so it knows when one comes to match.
    val whole = !searching || settingMatches(query, title)
    var empty by remember { mutableStateOf(false) }
    val hidden = searching && empty
    val shown = LocalSectionsShown.current
    SideEffect { shown?.set(title, !hidden) }
    // Listed in the page's order from its first frame; where each starts is known once it's laid out.
    if (anchors != null && title !in anchors) anchors[title] = UNPLACED_SECTION - 100 + anchors.size
    Column(
        (if (anchors != null) Modifier.onGloballyPositioned { anchors[title] = it.positionInParent().y.roundToInt() } else Modifier)
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                if (hidden) layout(placeable.width, 0) {} else layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            // Searching, the page sets no gap between sections, as hidden ones would leave theirs.
            .padding(bottom = if (searching) 22.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title.uppercase(),
            style = Theme[typography][eyebrow],
            color = Theme[colors][textTertiary],
            // Spoken as written, not spelled out in capitals.
            modifier = Modifier.padding(start = 6.dp).semantics {
                heading()
                contentDescription = title
            },
        )
        Surface(Modifier.fillMaxWidth()) {
            CompositionLocalProvider(LocalSettingsQuery provides if (whole) "" else query) {
                Column(Modifier.onSizeChanged { empty = it.height == 0 }, content = content)
            }
        }
    }
}

@Composable
internal fun Divider() {
    // Searching, the rows that are left stand alone; a rule would mark where hidden ones were.
    if (LocalSettingsQuery.current.isNotBlank() || LocalLunaSettingsRecorder.current != null) return
    Box(Modifier.lunaDivider().padding(horizontal = 14.dp).fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
}

/** The whole row opens the picker; a bot keeps its face, either session choice uses the phone. */
@Composable
internal fun CallTargetRow(target: CallTarget, faces: BotFaces, onClick: () -> Unit) {
    val bot = target.profile?.let { name -> faces.bots.firstOrNull { it.name == name } ?: Bot(name = name, displayName = target.label) }
    val title = stringResource(Res.string.settings_call_target)
    // A new session's stored label is English: it's said in the app's language (upstream #418).
    val label = if (target.profile == null && target.sessionId == null) stringResource(Res.string.call_target_new_session) else bot?.label ?: target.label
    val detail = stringResource(Res.string.settings_call_target_detail)
    if (!settingRowShown(title, label, detail)) return
    if (LocalLunaSettingsLook.current) {
        LunaValueRow(title, detail, label, onClick, Modifier.lunaSettingTarget(title))
        return
    }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (bot != null) BotAvatar(bot, faces.picture(bot), size = 32.dp)
        else Box(Modifier.size(32.dp).background(Theme[colors][accent], RoundedCornerShape(Theme[radii][radiusSmall])), contentAlignment = Alignment.Center) {
            UnstyledIcon(Lucide.Phone, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(label, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
}

/** A label with its control underneath, for controls too wide to sit at the end of a row. */
@Composable
internal fun Field(title: String, detail: String? = null, value: String? = null, control: @Composable () -> Unit) {
    if (!settingRowShown(title, detail, value)) return
    val luna = LocalLunaSettingsLook.current
    Column(Modifier.fillMaxWidth().lunaSettingTarget(title).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (luna) {
                // A slider's value sits at the end of its title.
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LunaRowTitle(title, Theme[colors][text], Modifier.weight(1f))
                    if (value != null) Text(value, style = Theme[typography][body], color = Theme[colors][textSecondary])
                }
                if (detail != null) LunaCaption(detail)
            } else {
                Text(title, style = Theme[typography][body], color = Theme[colors][text])
                if (detail != null) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
        }
        control()
    }
}

/** A setting that's on or off: the whole row toggles. An [icon] sits on a small tile before the title. */
@Composable
internal fun SwitchRow(title: String, detail: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit, icon: ImageVector? = null, enabled: Boolean = true, titleColor: Color? = null) {
    if (!settingRowShown(title, detail)) return
    val luna = LocalLunaSettingsLook.current
    Row(
        Modifier
            .fillMaxWidth()
            .lunaSettingTarget(title)
            .handCursor()
            .alpha(if (enabled) 1f else 0.45f)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A switch has no icon in Settings, so every row's words start at one edge.
        if (icon != null && !luna) IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (luna) {
                LunaRowTitle(title, titleColor ?: Theme[colors][text])
                if (detail != null) LunaCaption(detail)
            } else {
                Text(title, style = Theme[typography][body], color = titleColor ?: Theme[colors][text])
                if (detail != null) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
        }
        Switch(checked)
    }
}

@Composable
internal fun IconTile(icon: ImageVector) {
    if (LocalLunaSettingsLook.current) {
        LunaRoundIcon(icon, size = 34.dp)
        return
    }
    Box(
        Modifier.size(32.dp).background(Theme[colors][surface2], RoundedCornerShape(Theme[radii][radiusSmall])),
        contentAlignment = Alignment.Center,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(15.dp))
    }
}

/**
 * One 30dp swatch per accent preset, drawn in the accent the current light or dark scheme would use, the
 * picked one ringed in its own colour. Each is a 48dp touch target; on a narrow phone or with a large display
 * size the row wraps.
 */
@Composable
internal fun AccentPicker(selected: AccentPalette, onSelect: (AccentPalette) -> Unit) {
    val dark = Theme[colors][background].luminance() < 0.5f
    FlowRow(Modifier.selectableGroup()) {
        AccentPalette.all.forEach { palette ->
            val isSelected = palette == selected
            val color = if (dark) palette.dark.accent else palette.light.accent
            // A colour's name, tooltip and all, in the app's language.
            val name = accentName(palette)
            // A colour's name, for a pointer that rests on it.
            Tooltip(name) {
                Box(
                    Modifier
                        .size(MinTouchTarget)
                        .clip(CircleShape)
                        .handCursor()
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(palette) })
                        .semantics { contentDescription = name },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .border(2.dp, if (isSelected) color else Color.Transparent, CircleShape)
                            .padding(4.dp)
                            .background(color, CircleShape),
                    )
                }
            }
        }
    }
}

/**
 * The text sizes as stops on a track, small "A" to large "A", the current one named underneath. Tap or drag
 * to a stop; screen readers adjust it like any slider.
 */
@Composable
internal fun TextSizeSlider(selected: TextSize, onSelect: (TextSize) -> Unit) {
    val sizes = TextSize.entries
    val index = sizes.indexOf(selected)
    val last = sizes.lastIndex
    val onPick by rememberUpdatedState(onSelect)
    val current by rememberUpdatedState(index)
    // Only a new stop is saved: a drag reports every move.
    val pick = { to: Int -> if (to != current) onPick(sizes[to]) }
    // The "A"s keep one size whatever text size is picked, so the track never moves under the finger.
    val fontScale = LocalDensity.current.fontScale
    val textSizeA11y = stringResource(Res.string.settings_text_size)
    val sizeName = textSizeLabel(selected)
    // A keyboard reaches it with Tab and steps it with the arrows, Home and End, as a desktop's sliders go.
    var keyFocused by remember { mutableStateOf(false) }
    val keys = if (!isDesktop) Modifier else Modifier
        .onFocusChanged { keyFocused = it.isFocused }
        .focusable()
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            val to = when (event.key) {
                Key.DirectionLeft, Key.DirectionDown -> current - 1
                Key.DirectionRight, Key.DirectionUp -> current + 1
                Key.MoveHome -> 0
                Key.MoveEnd -> last
                else -> return@onKeyEvent false
            }
            pick(to.coerceIn(0, last))
            true
        }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(20.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                Text("A", style = Theme[typography][label].copy(fontSize = (12 / fontScale).sp), color = Theme[colors][textTertiary])
            }
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .height(MinTouchTarget)
                    .handCursor()
                    .then(keys)
                    .semantics {
                        contentDescription = textSizeA11y
                        stateDescription = sizeName
                        progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..last.toFloat(), steps = last - 1)
                        setProgress { target ->
                            pick(target.roundToInt().coerceIn(0, last))
                            true
                        }
                    }
                    .pointerInput(last) {
                        // Stops sit half a thumb in from each end, where the thumb's centre can reach.
                        val inset = (SLIDER_THUMB / 2).toPx()
                        fun at(x: Float) = ((x - inset) / (size.width - inset * 2) * last).roundToInt().coerceIn(0, last)
                        detectTapGestures { pick(at(it.x)) }
                    }
                    .pointerInput(last) {
                        val inset = (SLIDER_THUMB / 2).toPx()
                        fun at(x: Float) = ((x - inset) / (size.width - inset * 2) * last).roundToInt().coerceIn(0, last)
                        detectHorizontalDragGestures { change, _ -> pick(at(change.position.x)) }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                val fraction = index.toFloat() / last
                val inset = SLIDER_THUMB / 2
                val track = Modifier.padding(horizontal = inset - 3.dp)
                Box(track.fillMaxWidth().height(4.dp).background(Theme[colors][surface3], CircleShape))
                Box(
                    track
                        .width(6.dp + (maxWidth - SLIDER_THUMB) * fraction)
                        .height(4.dp)
                        .background(Theme[colors][accent], CircleShape),
                )
                // The stops, each a dot centred where the thumb's centre lands; the passed ones in the accent.
                Row(track.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    sizes.forEachIndexed { i, _ ->
                        Box(Modifier.size(6.dp).background(if (i <= index) Theme[colors][accent] else Theme[colors][textMuted], CircleShape))
                    }
                }
                Box(
                    Modifier
                        .offset { IntOffset(((maxWidth - SLIDER_THUMB) * fraction).roundToPx(), 0) }
                        .size(SLIDER_THUMB)
                        .dropShadow(CircleShape, Shadow(radius = 8.dp, color = Color.Black.copy(alpha = 0.35f), offset = DpOffset(0.dp, 2.dp)))
                        .background(Color.White, CircleShape)
                        // The keyboard's focus shows as a ring in the accent, as a button's does.
                        .then(if (keyFocused) Modifier.border(2.dp, Theme[colors][accent], CircleShape) else Modifier),
                )
            }
            Box(Modifier.width(20.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                Text("A", style = Theme[typography][label].copy(fontSize = (18 / fontScale).sp), color = Theme[colors][textTertiary])
            }
        }
        if (!LocalLunaSettingsLook.current) Text(
            sizeName,
            style = Theme[typography][label].copy(fontSize = 12.sp),
            color = Theme[colors][accentText],
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
        )
    }
}

private val SLIDER_THUMB = 22.dp

/** The theme modes as the Theme control names them. */
@Composable
internal fun themeModeLabel(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.System -> Res.string.settings_theme_system
        ThemeMode.Light -> Res.string.settings_theme_light
        ThemeMode.Dark -> Res.string.settings_theme_dark
    },
)

/** How faintly the chat background shows, as the Background strength control names it. */
@Composable
internal fun wallpaperStrengthLabel(strength: WallpaperStrength): String = stringResource(
    when (strength) {
        WallpaperStrength.Faint -> Res.string.wallpaper_faint
        WallpaperStrength.Medium -> Res.string.wallpaper_medium
        WallpaperStrength.Strong -> Res.string.wallpaper_strong
    },
)

/** The text sizes as the slider names them. */
@Composable
internal fun textSizeLabel(size: TextSize): String = stringResource(
    when (size) {
        TextSize.Small -> Res.string.text_size_small
        TextSize.Default -> Res.string.text_size_default
        TextSize.Large -> Res.string.text_size_large
        TextSize.Largest -> Res.string.text_size_largest
    },
)

/**
 * What the phone's speech recognizer listens for, picked from a menu under the row: System default (the phone's
 * own language) first, then [DictationLanguages] by their own names, so anyone finds theirs whatever the app is in.
 */
@Composable
internal fun DictationLanguageRow(selected: DictationLanguage?, onSelect: (DictationLanguage?) -> Unit) {
    val title = stringResource(Res.string.settings_dictation_language)
    val system = stringResource(Res.string.settings_language_system)
    val detail = selected?.endonym ?: system
    if (!settingRowShown(title, detail)) return
    var open by remember { mutableStateOf(false) }
    val luna = LocalLunaSettingsLook.current
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        maxHeight = 420.dp,
        items = {
            MenuChoice(system, Lucide.Smartphone, selected = selected == null, onClick = { onSelect(null) })
            for (language in DictationLanguages) {
                MenuChoice(language.endonym, Lucide.Languages, selected = language == selected, onClick = { onSelect(language) })
            }
        },
    ) {
        if (luna) {
            LunaValueRow(title, null, detail, onClick = { open = true }, Modifier.lunaSettingTarget(title))
            return@DropdownMenu
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = true }.padding(horizontal = 14.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(Lucide.Languages)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][text])
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
    }
}

/** Who writes down dictation, as the Dictate with control names it. */
@Composable
internal fun dictationEngineLabel(engine: DictationEngine): String = stringResource(
    when (engine) {
        DictationEngine.Device -> Res.string.dictation_device
        DictationEngine.Gateway -> Res.string.dictation_gateway
    },
)

/** What a message sent mid-reply does, as the Send control names it. */
@Composable
internal fun runningSendLabel(mode: RunningSend): String = stringResource(
    when (mode) {
        RunningSend.Steer -> Res.string.running_send_steer_label
        RunningSend.Queue -> Res.string.running_send_queue_label
        RunningSend.StopAndSend -> Res.string.running_send_stop_and_send_label
        RunningSend.Redirect -> Res.string.composer3_redirect_label
    },
)

/** The same, as the sentence under the control quotes it. */
@Composable
internal fun runningSendSummary(mode: RunningSend): String = stringResource(
    when (mode) {
        RunningSend.Steer -> Res.string.running_send_steer
        RunningSend.Queue -> Res.string.running_send_queue
        RunningSend.StopAndSend -> Res.string.running_send_stop_and_send
        RunningSend.Redirect -> Res.string.composer3_redirect
    },
)

/** An accent swatch's name for screen readers and tooltips; a palette the catalogue doesn't know keeps its name. */
@Composable
private fun accentName(palette: AccentPalette): String {
    // The palette's own name is the stored setting and stays English, so it's matched on the palette.
    val key = when (palette) {
        AccentPalette.Blue -> Res.string.accent_blue
        AccentPalette.Violet -> Res.string.accent_violet
        AccentPalette.Green -> Res.string.accent_green
        AccentPalette.Orange -> Res.string.accent_orange
        AccentPalette.Pink -> Res.string.accent_pink
        AccentPalette.Teal -> Res.string.accent_teal
        else -> null
    }
    return if (key != null) stringResource(key) else palette.name
}


/** A setting that only shows a [value]; [alert], when set, says under it what needs doing. */
@Composable
internal fun InfoRow(title: String, value: String, alert: String? = null) {
    if (!settingRowShown(title, value)) return
    Column(Modifier.fillMaxWidth().lunaSettingTarget(title).padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LunaRowTitle(title, Theme[colors][text])
        // A desktop's mouse can select and copy it (a version, an address), as a desktop's About panel allows.
        CopyableOnDesktop { Text(value, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis) }
        if (alert != null) CopyableOnDesktop { Text(alert, style = Theme[typography][bodySmall], color = Theme[colors][warning]) }
    }
}

@Composable
internal fun ActionRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    if (!settingRowShown(title)) return
    Row(
        Modifier.fillMaxWidth().heightIn(min = PageRowHeight).lunaSettingTarget(title).handCursor().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = if (isDesktop) 6.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon)
        LunaRowTitle(title, Theme[colors][text])
    }
}

// What the feature does, then (where the desktop grants the shortcut) where that stands.
@Composable
internal fun quickEntryDetail(): String {
    val status = QuickEntryHotkey.status ?: return stringResource(Res.string.settings_quick_entry_detail, keysLabel("Ctrl+Shift+Space"))
    return stringResource(Res.string.settings_quick_entry_detail_portal) + " " + when (status.state) {
        QuickEntryHotkey.State.Off -> stringResource(Res.string.settings_quick_entry_off)
        QuickEntryHotkey.State.Binding -> stringResource(Res.string.settings_quick_entry_binding)
        QuickEntryHotkey.State.Bound -> stringResource(Res.string.settings_quick_entry_bound,
            status.trigger ?: stringResource(Res.string.settings_quick_entry_desktop_choice))
        QuickEntryHotkey.State.Unassigned -> stringResource(Res.string.settings_quick_entry_unassigned)
        QuickEntryHotkey.State.Declined -> stringResource(Res.string.settings_quick_entry_declined)
        QuickEntryHotkey.State.Unavailable -> stringResource(Res.string.settings_quick_entry_unavailable)
    }
}
