package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.ArrowLeftRight
import com.composables.icons.lucide.BellRing
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Cat
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.CloudDownload
import com.composables.icons.lucide.CloudUpload
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.LayoutList
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.PanelLeft
import com.composables.icons.lucide.PanelTop
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Undo2
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.Vibrate
import com.composables.icons.lucide.Watch
import com.composables.icons.lucide.WrapText
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.backup.TurnBackOn
import dev.hermeskotlin.core.bots.SidebarMode
import dev.hermeskotlin.core.gateway.HermesVersion
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.push.PushStatus
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.CallTarget
import dev.hermeskotlin.core.settings.DictationEngine
import dev.hermeskotlin.core.settings.RunningSend
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.core.settings.WallpaperStrength
import dev.hermeskotlin.core.voice.dictationLanguageFor
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.LocalAppVersion
import dev.hermeskotlin.ui.QuickEntryHotkey
import dev.hermeskotlin.ui.Shortcut
import dev.hermeskotlin.ui.bots.BotFaces
import dev.hermeskotlin.ui.hasVoice
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.keysLabel
import dev.hermeskotlin.ui.macKeys
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.navIcon
import dev.hermeskotlin.ui.sessions.navLabel
import dev.hermeskotlin.ui.systemTraySupported
import dev.hermeskotlin.ui.update.UpdateBanner
import dev.hermeskotlin.ui.zoomAfter
import org.jetbrains.compose.resources.stringResource

/** Everything Settings' pages are drawn from, as [SettingsView] got it. */
internal class LunaSettingsDeps(
    val settings: AppSettings,
    val info: GatewayInfo = GatewayInfo(),
    val gatewayUrl: String = "https://gateway.example",
    val onUpdate: ((AppSettings) -> AppSettings) -> Unit = {},
    val onSignOut: () -> Unit = {},
    val onOpenGateways: () -> Unit = {},
    val gatewayName: String = gatewayUrl.substringAfter("://").trimEnd('/'),
    val onCheckConnection: () -> Unit = {},
    val gateway: SavedGateway? = null,
    val primary: Boolean = true,
    val onSetPrimary: (SavedGateway) -> Unit = {},
    val onRenameGateway: (SavedGateway, String) -> Unit = { _, _ -> },
    val onSetClientCert: (SavedGateway, String?) -> Unit = { _, _ -> },
    val onRemoveGateway: (SavedGateway) -> Unit = {},
    val push: PushStatus = PushStatus(),
    val pushAvailable: Boolean = !isDesktop,
    val pushTest: Boolean? = null,
    val onPushAnywhere: (Boolean) -> Unit = {},
    val onPushTest: () -> Unit = {},
    val onPushUpdate: () -> Unit = {},
    val wallpaper: ImageBitmap? = null,
    val hasWallpaper: Boolean = wallpaper != null,
    val wallpaperError: String? = null,
    val onChooseWallpaper: () -> Unit = {},
    val onRemoveWallpaper: () -> Unit = {},
    val onOpenPhoneTools: () -> Unit = {},
    val desktopAgentCards: @Composable () -> Unit = {},
    val assistantEntryChat: @Composable () -> Unit = {},
    val quickEntryAvailable: Boolean = !macKeys,
    val trayAvailable: Boolean = systemTraySupported,
    val botFaces: BotFaces = BotFaces(),
    val onChooseCallTarget: () -> Unit = {},
    val appIcon: AppIcon = AppIcon.Blue,
    val onOpenAppIcon: () -> Unit = {},
    val language: AppLanguage? = null,
    val onOpenLanguage: () -> Unit = {},
    val onOpenStartInstruction: () -> Unit = {},
    val onOpenConnectedDevices: () -> Unit = {},
    val onOpenSidebarPages: () -> Unit = {},
    val onOpenCredits: () -> Unit = {},
    val onOpenVault: () -> Unit = {},
    val gatewayAdminRows: @Composable () -> Unit = {},
    val suggestions: SuggestionsPlugin = SuggestionsPlugin.Checking,
    val onInstallSuggestions: () -> Unit = {},
    val onCheckSuggestions: () -> Unit = {},
    val backup: BackupRows = BackupRows(),
)

/** Whether [page] has anything on this platform; the root and the category pages leave out those that don't. */
internal fun lunaSettingsPageShown(page: LunaSettingsPage): Boolean = when (page) {
    LunaSettingsPage.Voice, LunaSettingsPage.VoiceChat, LunaSettingsPage.VoiceDictation, LunaSettingsPage.VoiceReadAloud,
    LunaSettingsPage.VoiceEngines -> hasVoice
    LunaSettingsPage.VoiceWake -> hasVoice && !isDesktop
    LunaSettingsPage.Phone, LunaSettingsPage.Shortcuts, LunaSettingsPage.PhoneTools, LunaSettingsPage.ConnectedDevices,
    LunaSettingsPage.SensitivePowers, LunaSettingsPage.Triggers, LunaSettingsPage.Messages4, LunaSettingsPage.PhoneControl4 -> !isDesktop
    LunaSettingsPage.Desktop -> isDesktop
    else -> true
}

/** The rows of [page]: a page Settings draws, or (for the search only) a page of its own it opens. */
@Composable
internal fun LunaSettingsPageBody(page: LunaSettingsPage, d: LunaSettingsDeps, onOpen: (LunaSettingsPage) -> Unit) {
    when (page) {
        LunaSettingsPage.Root, LunaSettingsPage.Search -> Unit
        LunaSettingsPage.Account -> AccountPage(d)
        LunaSettingsPage.Appearance -> AppearancePage(d)
        LunaSettingsPage.Chats -> ChatsPage(onOpen)
        LunaSettingsPage.ChatsReading -> ChatsReadingPage(d)
        LunaSettingsPage.ChatsReplies -> ChatsRepliesPage(d)
        LunaSettingsPage.ChatsComposer -> ChatsComposerPage(d)
        LunaSettingsPage.ChatsModels -> ChatsModelsPage(d)
        LunaSettingsPage.ChatsList -> ChatsListPage(d)
        LunaSettingsPage.ChatsEvents -> LunaGroup(null) { GatewayEventsSettingsRows(d.settings, d.onUpdate) }
        LunaSettingsPage.ChatsScreenUse -> LunaStack {
            LunaGroup(null) { ScreenUseSettingsRows(d.settings, d.onUpdate) }
            // Watching a bot's screen: what the gateway offers, and Copy and Paste with it (botscreen/).
            dev.hermeskotlin.ui.botscreen.BotScreenSettingsSection(d.settings, d.onUpdate)
            // Hermes's browser beside the chat, opening by itself while it browses (browser4/).
            dev.hermeskotlin.ui.browser4.Browser4SettingsSection(d.settings, d.onUpdate)
        }
        LunaSettingsPage.Voice -> VoicePage(d, onOpen)
        LunaSettingsPage.VoiceChat -> VoiceChatPage(d)
        LunaSettingsPage.VoiceDictation -> VoiceDictationPage(d)
        LunaSettingsPage.VoiceWake -> VoiceWakePage(d)
        LunaSettingsPage.VoiceReadAloud -> VoiceReadAloudPage(d)
        LunaSettingsPage.VoiceEngines -> LunaGroup(null) {
            SpeechEnginesSettings(d.settings, d.onUpdate, d.gatewayUrl)
            // Whisper's phantom phrases dropped (voice4, Voice4SettingsRows.kt).
            Voice4PhantomRow(d.settings, d.onUpdate)
        }
        LunaSettingsPage.Notifications -> NotificationsPage(d)
        LunaSettingsPage.Phone -> PhonePage(d)
        LunaSettingsPage.Shortcuts -> ShortcutsPage(d)
        LunaSettingsPage.Privacy -> PrivacyPage(d)
        LunaSettingsPage.Backup -> BackupPage(d)
        LunaSettingsPage.About -> AboutPage(d)
        LunaSettingsPage.Desktop -> DesktopPage(d)
        // Pages of their own, drawn here only for the search's index (stateless views, no back handler).
        LunaSettingsPage.SidebarPages -> SidebarPagesView(d.settings, d.onUpdate, onBack = {}, pushAvailable = d.pushAvailable)
        LunaSettingsPage.NotifyMore -> Notify3SettingsView(d.settings, d.onUpdate, onBack = {})
        LunaSettingsPage.Approvals -> dev.hermeskotlin.ui.approvals3.Approvals3SettingsView(d.settings, d.onUpdate, onBack = {})
        LunaSettingsPage.PhoneTools -> if (!isDesktop) PhoneToolsView(
            settings = d.settings,
            status = dev.hermeskotlin.core.phone.PhoneToolsStatus(),
            recent = emptyList(),
            onBack = {},
            onAll = {},
            onTool = { _, _ -> },
            onSetUp = {},
        )
        LunaSettingsPage.ConnectedDevices -> if (!isDesktop) ConnectedDevicesView(d.settings, d.onUpdate, onBack = {})
        LunaSettingsPage.SensitivePowers -> if (!isDesktop) SensitiveControlSettingsView(d.settings, d.onUpdate, phone = null, onBack = {})
        LunaSettingsPage.Triggers -> if (!isDesktop) EntryAutomation3SettingsView(d.settings, d.onUpdate, phone = null, onBack = {})
        LunaSettingsPage.Messages4 -> if (!isDesktop) Messages4SettingsView(d.settings, d.onUpdate, phone = null, rules = emptyList(), stats = null, onRemoveRule = {}, onBack = {})
        LunaSettingsPage.PhoneControl4 -> if (!isDesktop) PhoneControl4SettingsView(d.settings, d.onUpdate, phone = null, session = null, now = 0L, onBack = {})
    }
}

/** The root: the lead card for the account, then the categories in their groups. */
@Composable
internal fun LunaSettingsRoot(d: LunaSettingsDeps, onOpen: (LunaSettingsPage) -> Unit) {
    LunaStack(spacing = 18.dp) {
        LunaGroup(null) {
            LunaPageLink(
                LunaSettingsPage.Account,
                subtitle = listOf(d.gatewayName, d.info.userLabel ?: stringResource(Res.string.settings_signed_in)).joinToString(" · "),
                onOpen = onOpen,
            )
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_app)) {
            LunaPageLink(LunaSettingsPage.Appearance, stringResource(Res.string.luna_settings_appearance_detail), onOpen)
            Divider()
            LunaPageLink(LunaSettingsPage.Chats, stringResource(Res.string.luna_settings_chats_detail), onOpen)
            if (lunaSettingsPageShown(LunaSettingsPage.Voice)) {
                Divider()
                LunaPageLink(LunaSettingsPage.Voice, stringResource(Res.string.luna_settings_voice_detail), onOpen)
            }
            Divider()
            LunaPageLink(LunaSettingsPage.Notifications, stringResource(Res.string.luna_settings_notifications_detail), onOpen)
        }
        LunaGroup(stringResource(if (isDesktop) Res.string.luna_settings_group_computer else Res.string.luna_settings_group_phone)) {
            if (isDesktop) {
                LunaPageLink(LunaSettingsPage.Desktop, stringResource(Res.string.luna_settings_desktop_detail), onOpen)
                Divider()
                LunaPageLink(LunaSettingsPage.Privacy, stringResource(Res.string.luna_settings_privacy_detail_desktop), onOpen)
            } else {
                LunaPageLink(LunaSettingsPage.Phone, stringResource(Res.string.luna_settings_phone_detail), onOpen)
                Divider()
                LunaPageLink(LunaSettingsPage.Shortcuts, stringResource(Res.string.luna_settings_shortcuts_detail), onOpen)
                Divider()
                LunaPageLink(LunaSettingsPage.Privacy, stringResource(Res.string.luna_settings_privacy_detail), onOpen)
            }
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_data)) {
            LunaPageLink(LunaSettingsPage.Backup, stringResource(Res.string.luna_settings_backup_detail), onOpen)
            Divider()
            val version = LocalAppVersion.current
            LunaPageLink(
                LunaSettingsPage.About,
                if (version != null) stringResource(Res.string.luna_settings_about_detail, version) else stringResource(Res.string.luna_settings_about_detail_unknown),
                onOpen,
            )
        }
    }
}

// ---- Account & gateways ----

@Composable
private fun AccountPage(d: LunaSettingsDeps) {
    LunaStack {
        AccountCard(
            gatewayName = d.gatewayName,
            gatewayUrl = d.gatewayUrl,
            userLabel = d.info.userLabel,
            onCheck = d.onCheckConnection,
            gateway = d.gateway,
            primary = d.primary,
            onSetPrimary = d.onSetPrimary,
            onRename = d.onRenameGateway,
            onSetClientCert = d.onSetClientCert,
            onRemove = d.onRemoveGateway,
        )
        // The gateway's connection options, troubleshooting, the phone's setup, what works (reach/ReachHooks.kt).
        dev.hermeskotlin.ui.reach.ReachSettingsSection(d.gateway)
        // Ways in: SSH, the encrypted relay, the built-in tailnet node, the SSH terminal (transport/Transports4Pages.kt).
        dev.hermeskotlin.ui.transport.Transports4SettingsSection(d.gateway)
        // The gateway PC's clipboard and the notes vault on it (desktop4/Desktop4Pages.kt).
        dev.hermeskotlin.ui.desktop4.Desktop4GatewaySection(d.gateway)
        LunaGroup(stringResource(Res.string.luna_settings_group_gateway)) {
            d.gatewayAdminRows()
            Divider()
            ActionRow(stringResource(Res.string.common_check_connection), Lucide.Activity, d.onCheckConnection)
            Divider()
            ActionRow(stringResource(Res.string.settings_switch_gateway), Lucide.ArrowLeftRight, d.onOpenGateways)
            // A setup QR code for another device (ConnectPairSettings.kt).
            ConnectPairRow(d.gateway)
            // Sign a computer in from this phone by its QR code (signin4/Signin4PairPhone.kt).
            dev.hermeskotlin.ui.signin4.Signin4PairComputerRow(d.gateway)
            // The reverse proxy's saved login, to change or forget (signin4/Signin4ProxyLogin.kt).
            dev.hermeskotlin.ui.signin4.Signin4ProxyLoginSettingsRow(d.gateway)
            // Nous Portal's account, billing, connectors and Hermes Cloud, behind this one row (agents4/PortalPage.kt).
            dev.hermeskotlin.ui.agents4.PortalSettingsRow()
            Divider()
            ActionRow(stringResource(Res.string.settings_sign_out), Lucide.LogOut, d.onSignOut)
        }
    }
}

// ---- Appearance ----

@Composable
private fun AppearancePage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_theme)) {
            Field(stringResource(Res.string.settings_theme)) {
                // The control takes its labels as a plain lambda, so the words are resolved first.
                val themeLabels = ThemeMode.entries.associateWith { themeModeLabel(it) }
                SegmentedControl(
                    options = ThemeMode.entries,
                    selected = settings.theme,
                    onSelect = { mode -> onUpdate { it.copy(theme = mode) } },
                    optionLabel = { themeLabels.getValue(it) },
                    optionIcon = {
                        when (it) {
                            ThemeMode.System -> if (isDesktop) Lucide.Monitor else Lucide.Smartphone
                            ThemeMode.Light -> Lucide.Sun
                            ThemeMode.Dark -> Lucide.Moon
                        }
                    },
                )
            }
            Divider()
            Field(stringResource(Res.string.settings_accent), detail = stringResource(Res.string.settings_accent_detail)) {
                AccentPicker(
                    selected = AccentPalette.named(settings.accent),
                    onSelect = { palette -> onUpdate { it.copy(accent = palette.name) } },
                )
            }
            PortAppearanceRows(settings, onUpdate)
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_pure_black),
                detail = stringResource(Res.string.settings_pure_black_detail),
                checked = settings.pureBlack,
                onCheckedChange = { on -> onUpdate { it.copy(pureBlack = on) } },
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_glow),
                detail = stringResource(Res.string.settings_glow_detail),
                checked = settings.glow,
                onCheckedChange = { on -> onUpdate { it.copy(glow = on) } },
            )
        }
        LunaGroup(stringResource(Res.string.look4_schedule_title)) { dev.hermeskotlin.ui.look4.Look4ScheduleRows(settings, onUpdate) }
        // Luna's sky: stars, the moonlight glow and the real moon (LunaSkySettingsRows.kt).
        LunaGroup(stringResource(Res.string.luna_sky)) { LunaSkySettingsRows(settings, onUpdate) }
        // The E Ink look and volume-key paging (eink4/EInk4SettingsRows.kt).
        LunaGroup(stringResource(Res.string.eink4_group)) { dev.hermeskotlin.ui.eink4.EInk4SettingsRows(settings, onUpdate) }
        LunaGroup(stringResource(Res.string.luna_settings_group_style)) {
            // Typeface, the gateway's skin, palette editor and saved themes, high contrast, blob faces, pet, wallpaper.
            dev.hermeskotlin.ui.appearance3.Appearance3SettingsRows(settings, onUpdate)
            Divider()
            dev.hermeskotlin.ui.look4.Look4ThemeRequestRow()
            Divider()
            dev.hermeskotlin.ui.look4.Look4AvatarRows(settings, onUpdate)
            Divider()
            Field(stringResource(Res.string.settings_chat_background), detail = stringResource(Res.string.settings_chat_background_detail)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (d.wallpaper != null) {
                        val shape = RoundedCornerShape(Theme[radii][radiusMedium])
                        Image(
                            d.wallpaper,
                            contentDescription = stringResource(Res.string.settings_chat_background_current),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 40.dp, height = 64.dp).clip(shape).border(1.dp, Theme[colors][stroke], shape),
                        )
                    }
                    Button(
                        if (d.hasWallpaper) stringResource(Res.string.common_change) else stringResource(Res.string.common_choose_photo),
                        onClick = d.onChooseWallpaper,
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.Image,
                    )
                    if (d.hasWallpaper) {
                        Button(stringResource(Res.string.common_remove), onClick = d.onRemoveWallpaper, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                    }
                }
                if (d.wallpaperError != null) {
                    CopyableOnDesktop { Text(d.wallpaperError, style = Theme[typography][dev.hermeskotlin.designsystem.bodySmall], color = Theme[colors][danger]) }
                }
            }
            if (d.hasWallpaper) {
                Divider()
                Field(stringResource(Res.string.settings_background_strength), detail = stringResource(Res.string.settings_background_strength_detail)) {
                    // The control takes its labels as a plain lambda, so the words are resolved first.
                    val wallpaperLabels = WallpaperStrength.entries.associateWith { wallpaperStrengthLabel(it) }
                    SegmentedControl(
                        options = WallpaperStrength.entries,
                        selected = settings.wallpaperStrength,
                        onSelect = { strength -> onUpdate { it.copy(wallpaperStrength = strength) } },
                        optionLabel = { wallpaperLabels.getValue(it) },
                    )
                }
            }
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_text)) {
            Field(
                stringResource(Res.string.settings_text_size),
                detail = if (isDesktop) stringResource(Res.string.settings_text_size_desktop_detail) else stringResource(Res.string.settings_text_size_detail),
                value = textSizeLabel(settings.textSize),
            ) {
                TextSizeSlider(settings.textSize, onSelect = { size -> onUpdate { it.copy(textSize = size) } })
            }
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_opaque_composer),
                detail = stringResource(Res.string.settings_opaque_composer_detail),
                checked = settings.opaqueComposer,
                onCheckedChange = { on -> onUpdate { it.copy(opaqueComposer = on) } },
            )
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_icon_language)) {
            // The launcher's icon is the phone's; the desktop keeps its own.
            if (!isDesktop) NavRow(title = stringResource(Res.string.settings_app_icon), detail = stringResource(d.appIcon.labelRes), icon = Lucide.LayoutGrid, onClick = d.onOpenAppIcon)
            if (!isDesktop) Divider()
            NavRow(
                title = stringResource(Res.string.settings_language),
                detail = d.language?.endonym ?: stringResource(Res.string.settings_language_system),
                icon = Lucide.Languages,
                onClick = d.onOpenLanguage,
            )
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_sidebar)) {
            if (isDesktop) {
                SwitchRow(
                    title = stringResource(Res.string.settings_projects_as_list),
                    detail = stringResource(Res.string.settings_projects_as_list_detail),
                    checked = settings.projectsAsDropdown,
                    onCheckedChange = { on -> onUpdate { it.copy(projectsAsDropdown = on) } },
                )
                Divider()
            }
            SwitchRow(
                title = stringResource(Res.string.settings_sidebar_switch),
                detail = stringResource(Res.string.settings_sidebar_switch_detail),
                checked = settings.sidebarModeSwitch,
                onCheckedChange = { on -> onUpdate { it.copy(sidebarModeSwitch = on) } },
            )
            // Without the switch, which side the sidebar shows is picked here.
            if (!settings.sidebarModeSwitch) {
                Divider()
                Field(stringResource(Res.string.settings_sidebar_view), detail = stringResource(Res.string.settings_sidebar_view_detail)) {
                    // The control takes its labels as a plain lambda, so the words are resolved first.
                    val viewLabels = SidebarMode.entries.associateWith { stringResource(navLabel(it.page)) }
                    SegmentedControl(
                        options = SidebarMode.entries,
                        selected = settings.sidebarView,
                        onSelect = { view -> onUpdate { it.copy(sidebarView = view) } },
                        optionLabel = { viewLabels.getValue(it) },
                        optionIcon = { navIcon(it.page) },
                    )
                }
            }
            Divider()
            NavRow(
                title = stringResource(Res.string.settings_sidebar_pages),
                detail = sidebarPagesSummary(settings, d.pushAvailable),
                icon = Lucide.LayoutList,
                onClick = d.onOpenSidebarPages,
            )
        }
    }
}

// ---- Chats & replies ----

@Composable
private fun ChatsPage(onOpen: (LunaSettingsPage) -> Unit) {
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_conversation)) {
            LunaPageLink(LunaSettingsPage.ChatsReading, stringResource(Res.string.luna_settings_chats_reading_detail), onOpen)
            Divider()
            LunaPageLink(LunaSettingsPage.ChatsReplies, stringResource(Res.string.luna_settings_chats_replies_detail), onOpen)
            Divider()
            LunaPageLink(LunaSettingsPage.ChatsComposer, stringResource(Res.string.luna_settings_chats_composer_detail), onOpen)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_chats_more)) {
            LunaPageLink(LunaSettingsPage.ChatsModels, stringResource(Res.string.luna_settings_chats_models_detail), onOpen)
            Divider()
            LunaPageLink(LunaSettingsPage.ChatsList, stringResource(Res.string.luna_settings_chats_list_detail), onOpen)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_activity)) {
            LunaPageLink(LunaSettingsPage.ChatsEvents, stringResource(Res.string.luna_settings_chats_events_detail), onOpen)
            Divider()
            LunaPageLink(LunaSettingsPage.ChatsScreenUse, stringResource(Res.string.luna_settings_chats_screen_detail), onOpen)
        }
    }
}

@Composable
private fun ChatsReadingPage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_replies_show)) {
            PortReadingModeRow(settings, onUpdate)
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_show_reasoning),
                detail = stringResource(Res.string.settings_show_reasoning_detail),
                checked = settings.showReasoning,
                onCheckedChange = { on -> onUpdate { it.copy(showReasoning = on) } },
                icon = Lucide.Brain,
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_show_tool_activity),
                detail = stringResource(Res.string.settings_show_tool_activity_detail),
                checked = settings.showToolActivity,
                onCheckedChange = { on -> onUpdate { it.copy(showToolActivity = on) } },
                icon = Lucide.Wrench,
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_message_timestamps),
                detail = stringResource(Res.string.settings_message_timestamps_detail),
                checked = settings.showTimestamps,
                onCheckedChange = { on -> onUpdate { it.copy(showTimestamps = on) } },
                icon = Lucide.Clock,
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_wrap_code),
                detail = stringResource(Res.string.settings_wrap_code_detail),
                checked = settings.wrapCode,
                onCheckedChange = { on -> onUpdate { it.copy(wrapCode = on) } },
                icon = Lucide.WrapText,
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_show_pet),
                detail = stringResource(Res.string.settings_show_pet_detail),
                checked = settings.showPet,
                onCheckedChange = { on -> onUpdate { it.copy(showPet = on) } },
                icon = Lucide.Cat,
            )
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_links)) {
            SwitchRow(
                title = stringResource(Res.string.settings_link_previews),
                detail = stringResource(Res.string.settings_link_previews_detail),
                checked = settings.showLinkPreviews,
                onCheckedChange = { on -> onUpdate { it.copy(showLinkPreviews = on) } },
                icon = Lucide.Globe,
            )
            if (!isDesktop) {
                Divider()
                SwitchRow(
                    title = stringResource(Res.string.settings_open_web_links_in_browser),
                    detail = stringResource(Res.string.settings_open_web_links_in_browser_detail),
                    checked = settings.openWebLinksInBrowser,
                    onCheckedChange = { on -> onUpdate { it.copy(openWebLinksInBrowser = on) } },
                    icon = Lucide.ExternalLink,
                )
            }
        }
    }
}

@Composable
private fun ChatsRepliesPage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_cards)) {
            // Reply choices, drawn diagrams and charts, video cards, files changed, memory notice, PR card (ReplyCardsSettingsRows.kt).
            ReplyCardsSettingsRows(settings, onUpdate)
            // Sortable tables, the pinned column, JSON as a tree, reply formats (Replies4SettingsRows.kt).
            Replies4SettingsRows(settings, onUpdate)
            UiCards4SettingsRows(settings, onUpdate, d.gateway)
            OpenUiSettingsRow(settings, onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_markdown)) {
            // How replies are drawn: smooth streaming, chips, note-app links, auto-links, Markdown in my messages (Markdown3SettingsRows.kt).
            Markdown3SettingsRows(settings, onUpdate)
        }
        dev.hermeskotlin.ui.chatextras4.ChatExtras4SettingsGroup(settings, onUpdate) // For me (chatextras4)
        LunaGroup(stringResource(Res.string.luna_settings_group_suggestions)) {
            SwitchRow(
                title = stringResource(Res.string.settings_suggested_replies),
                detail = suggestionsDetail(settings.suggestedReplies, d.suggestions),
                checked = settings.suggestedReplies,
                onCheckedChange = { on -> onUpdate { it.copy(suggestedReplies = on) } },
                icon = Lucide.Lightbulb,
            )
            val suggestions = d.suggestions
            if (
                settings.suggestedReplies &&
                (suggestions == SuggestionsPlugin.Missing || suggestions is SuggestionsPlugin.Failed || suggestions == SuggestionsPlugin.NotListed)
            ) {
                var asked by remember { mutableStateOf(false) }
                Divider()
                ActionRow(stringResource(Res.string.settings_suggestions_install_row), Lucide.Download) { asked = true }
                SuggestionsInstallDialog(asked, onDismiss = { asked = false }) {
                    asked = false
                    d.onInstallSuggestions()
                }
            }
            if (settings.suggestedReplies && (suggestions == SuggestionsPlugin.NeedsRestart || suggestions == SuggestionsPlugin.Unknown)) {
                Divider()
                ActionRow(stringResource(Res.string.common_check_again), Lucide.RefreshCw, onClick = d.onCheckSuggestions)
            }
        }
    }
}

@Composable
private fun ChatsComposerPage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_sending)) {
            Field(
                stringResource(Res.string.settings_running_send),
                detail = stringResource(Res.string.settings_running_send_detail, runningSendSummary(settings.runningSend)),
            ) {
                // The control takes its labels as a plain lambda, so the words are resolved first.
                val sendLabels = RunningSend.entries.associateWith { runningSendLabel(it) }
                SegmentedControl(
                    options = RunningSend.entries,
                    selected = settings.runningSend,
                    onSelect = { mode -> onUpdate { it.copy(runningSend = mode) } },
                    optionLabel = { sendLabels.getValue(it) },
                )
            }
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_use_last_project),
                detail = stringResource(Res.string.settings_use_last_project_detail),
                checked = settings.useLastProject,
                onCheckedChange = { on -> onUpdate { it.copy(useLastProject = on) } },
                icon = Lucide.Folder,
            )
            // The outbox and background work: ConnectNotifySettings.kt.
            ConnectNotifyChatRows(settings, onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_prompts)) {
            NavRow(
                title = stringResource(Res.string.settings_start_instruction),
                // ifEmpty's lambda isn't composable, so the fallback is picked before the words are.
                detail = settings.startInstruction.trim().takeIf { it.isNotEmpty() }
                    ?: stringResource(Res.string.settings_start_instruction_none),
                icon = Lucide.MessageSquarePlus,
                onClick = d.onOpenStartInstruction,
                detailLines = 2,
            )
            // Saved prompts, trigger phrases, scheduling offers, `/` ranking, swipe to quote (Composer3SettingsRows.kt).
            Composer3SettingsRows(settings, onUpdate)
            Divider()
            SwitchRow(
                title = stringResource(Res.string.gwadmin_prompt_history),
                detail = stringResource(Res.string.gwadmin_prompt_history_detail),
                checked = settings.promptHistory,
                onCheckedChange = { on -> onUpdate { it.copy(promptHistory = on) } },
                icon = Lucide.History,
            )
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_attachments)) {
            // Pasted links, long pastes, video frames (files/FilesSettingsRows.kt).
            dev.hermeskotlin.ui.files.FilesAttachmentsSettingsRows(settings, onUpdate)
        }
    }
}

@Composable
private fun ChatsModelsPage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_replies)) {
            ModelsUsageChatRows(settings, onUpdate)
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_show_usage),
                detail = stringResource(Res.string.settings_show_usage_detail),
                checked = settings.showUsage,
                onCheckedChange = { on -> onUpdate { it.copy(showUsage = on) } },
                icon = Lucide.Gauge,
            )
            // The running reply's step meter and the chat's scheduled-jobs chip (Ops4SettingsRows.kt).
            Ops4ChatSettingsRows(settings, onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_recaps)) {
            // Recaps, the summary across bots, ticking tasks back into notes (ui/proactive).
            dev.hermeskotlin.ui.proactive.ProactiveSettingsRows(settings, onUpdate)
        }
    }
}

@Composable
private fun ChatsListPage(d: LunaSettingsDeps) {
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_transcript)) {
            TranscriptPortSettingsRows(d.settings, d.onUpdate)
            Transcript2SettingsRows(d.settings, d.onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_chat_list)) {
            Chats3SettingsRows(d.settings, d.onUpdate)
        }
        LunaGroup(stringResource(Res.string.port4_chatlist4_settings_group)) { dev.hermeskotlin.ui.chatlist4.ChatList4SettingsRows(d.settings, d.onUpdate) }
        LunaGroup(stringResource(Res.string.port4_chatnav4_settings_group)) { dev.hermeskotlin.ui.chatnav4.ChatNav4SettingsRows(d.settings, d.onUpdate) }
    }
}

// ---- Voice ----

@Composable
private fun VoicePage(d: LunaSettingsDeps, onOpen: (LunaSettingsPage) -> Unit) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_voice_chat)) {
            CallTargetRow(settings.callTargets[d.gatewayUrl] ?: CallTarget(), d.botFaces, d.onChooseCallTarget)
            Divider()
            LunaPageLink(LunaSettingsPage.VoiceChat, stringResource(Res.string.luna_settings_voice_chat_detail), onOpen)
        }
        LunaGroup(stringResource(Res.string.settings_dictation)) {
            SwitchRow(
                title = stringResource(Res.string.settings_dictation),
                detail = stringResource(Res.string.settings_dictation_detail),
                checked = settings.dictation,
                onCheckedChange = { on -> onUpdate { it.copy(dictation = on) } },
            )
            if (settings.dictation) {
                Divider()
                Field(
                    stringResource(Res.string.settings_dictate_with),
                    detail = when (settings.dictationEngine) {
                        DictationEngine.Device -> stringResource(Res.string.settings_dictate_device)
                        DictationEngine.Gateway -> stringResource(Res.string.settings_dictate_gateway)
                    },
                ) {
                    // The control takes its labels as a plain lambda, so the words are resolved first.
                    val dictationLabels = DictationEngine.entries.associateWith { dictationEngineLabel(it) }
                    SegmentedControl(
                        options = DictationEngine.entries,
                        selected = settings.dictationEngine,
                        onSelect = { engine -> onUpdate { it.copy(dictationEngine = engine) } },
                        optionLabel = { dictationLabels.getValue(it) },
                    )
                }
                // Only the phone's recognizer takes it: the gateway listens for the profile's stt.language.
                if (settings.dictationEngine == DictationEngine.Device) {
                    Divider()
                    DictationLanguageRow(
                        selected = dictationLanguageFor(settings.dictationLanguage),
                        onSelect = { language -> onUpdate { it.copy(dictationLanguage = language?.tag) } },
                    )
                }
            }
            Divider()
            LunaPageLink(
                LunaSettingsPage.VoiceDictation,
                stringResource(Res.string.luna_settings_voice_dictation_detail),
                onOpen,
                title = stringResource(Res.string.luna_settings_voice_dictation_more),
            )
        }
        if (lunaSettingsPageShown(LunaSettingsPage.VoiceWake)) {
            LunaGroup(stringResource(Res.string.luna_settings_group_hands_free)) {
                LunaPageLink(LunaSettingsPage.VoiceWake, stringResource(Res.string.luna_settings_voice_wake_detail), onOpen)
            }
        }
        LunaGroup(stringResource(Res.string.luna_settings_voice_read)) {
            LunaPageLink(LunaSettingsPage.VoiceReadAloud, stringResource(Res.string.luna_settings_voice_read_detail), onOpen)
            Divider()
            LunaPageLink(LunaSettingsPage.VoiceEngines, stringResource(Res.string.luna_settings_voice_engines_detail), onOpen)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_bedside)) {
            // Bedside mode: Port2ConnectLayoutSettings.kt.
            BedsideSettingsRows(settings, onUpdate)
            // The desk screen's glance and opening on charge (composer4/DeskScreen.kt).
            dev.hermeskotlin.ui.composer4.DeskScreenSettingsRows(settings, onUpdate)
        }
    }
}

@Composable
private fun VoiceChatPage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_voice_chat)) {
            VoiceAudioSettings(settings, onUpdate)
            TalkPhoneSettingsRows(settings, onUpdate)
            // Round 4's speech in and out: priming, the silent earphone microphone, digests, volume (Voice4SettingsRows.kt).
            Voice4ChatRows(settings, onUpdate)
            TalkWatch4SettingsRows(settings, onUpdate)
            Spoken4ChatSettings(settings, onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_listening)) {
            // From Short to Very patient, as a menu (Listening2Settings.kt).
            Listening2PauseRow(settings, onUpdate)
            VoiceListeningSettings(settings, onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_live_calls)) {
            LiveCallSettings(settings, onUpdate, callControls = liveCallControlsAvailable(), watch = !isDesktop)
            LiveCalls3SettingsRows(settings, onUpdate)
        }
        // Round 4's hands-free calls: own voice, room asides, quiet notifications, 'mm-hm', memory review (Handsfree4SettingsRows.kt).
        Handsfree4SettingsGroup(settings, onUpdate)
        LunaGroup(stringResource(Res.string.luna_settings_group_commands)) {
            InstantCommandsSettings(settings, onUpdate)
        }
    }
}

@Composable
private fun VoiceDictationPage(d: LunaSettingsDeps) {
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_cleanup)) {
            Listening2Settings(d.settings, d.onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_memos)) {
            Dictation3SettingsRows(d.settings, d.onUpdate, d.gatewayUrl)
        }
        // Other apps' audio, written down on the phone (listen4, Listen4PlaybackRows.kt).
        if (!isDesktop) LunaGroup(stringResource(Res.string.listen4_group_playback)) { Listen4PlaybackRows(d.settings, d.onUpdate) }
    }
}

@Composable
private fun VoiceWakePage(d: LunaSettingsDeps) {
    LunaStack {
        LunaGroup(stringResource(Res.string.port_ae_wake)) {
            // The phrase, its words, listening in the background (AssistantEntrySettings.kt).
            WakePhraseRows(d.settings, d.onUpdate)
            // Listen with: the recognizer or a keyword model (listen4, Listen4SettingsRows.kt).
            Listen4WakeRows(d.settings, d.onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_hands_free)) {
            // Hands-free listening, round 3: WakeListening3Settings.kt.
            WakeListening3SettingsRows(d.settings, d.onUpdate)
            Listen4CommandRow(d.settings, d.onUpdate)
        }
    }
}

@Composable
private fun VoiceReadAloudPage(d: LunaSettingsDeps) {
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_voice_read)) {
            VoiceOutputSettings(d.settings, d.onUpdate)
            Spoken4ListeningSettings(d.settings, d.onUpdate, d.gatewayUrl)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_voices)) {
            VoiceOutput3SettingsRows(d.settings, d.onUpdate, d.gatewayUrl)
        }
    }
}

// ---- Notifications & inbox ----

@Composable
private fun NotificationsPage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_alerts)) {
            SwitchRow(
                title = stringResource(Res.string.settings_notify_requests),
                detail = if (isDesktop) stringResource(Res.string.settings_notify_requests_desktop_detail) else stringResource(Res.string.settings_notify_requests_detail),
                checked = settings.notifyRequests,
                onCheckedChange = { on -> onUpdate { it.copy(notifyRequests = on) } },
                icon = Lucide.ShieldAlert,
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_notify_replies),
                detail = if (isDesktop) stringResource(Res.string.settings_notify_replies_desktop_detail) else stringResource(Res.string.settings_notify_replies_detail),
                checked = settings.notifyReplies,
                onCheckedChange = { on -> onUpdate { it.copy(notifyReplies = on) } },
                icon = Lucide.MessageCircle,
            )
            if (!isDesktop) {
                Divider()
                SwitchRow(
                    title = stringResource(Res.string.settings_live_updates),
                    detail = stringResource(Res.string.settings_live_updates_detail),
                    checked = settings.liveUpdates,
                    onCheckedChange = { on -> onUpdate { it.copy(liveUpdates = on) } },
                    icon = Lucide.BellRing,
                )
            }
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_notify_other_in_app),
                detail = stringResource(Res.string.settings_notify_other_in_app_detail),
                checked = settings.notifyOtherChatsInApp,
                onCheckedChange = { on -> onUpdate { it.copy(notifyOtherChatsInApp = on) } },
                icon = Lucide.BellRing,
            )
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_alerts_other_chats),
                detail = stringResource(Res.string.settings_alerts_other_chats_detail) + " " +
                    if (isDesktop) {
                        stringResource(Res.string.settings_alerts_desktop_next, keysLabel("Ctrl+Tab"))
                    } else {
                        stringResource(Res.string.settings_alerts_phone_next)
                    },
                checked = settings.otherChatsAlerts,
                onCheckedChange = { on -> onUpdate { it.copy(otherChatsAlerts = on) } },
                icon = Lucide.PanelLeft,
            )
            // What the alerts do, only while they're on.
            if (settings.otherChatsAlerts) {
                Divider()
                SwitchRow(
                    title = stringResource(Res.string.settings_banner_other_chats),
                    detail = stringResource(Res.string.settings_banner_other_chats_detail),
                    checked = settings.otherChatsBanner,
                    onCheckedChange = { on -> onUpdate { it.copy(otherChatsBanner = on) } },
                    icon = Lucide.PanelTop,
                )
                // A computer doesn't buzz.
                if (!isDesktop) Divider()
                if (!isDesktop) SwitchRow(
                    title = stringResource(Res.string.settings_vibrate_other_chats),
                    detail = stringResource(Res.string.settings_vibrate_other_chats_detail),
                    checked = settings.otherChatsVibrate,
                    onCheckedChange = { on -> onUpdate { it.copy(otherChatsVibrate = on) } },
                    icon = Lucide.Vibrate,
                )
            }
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_rules)) {
            // Categories, quiet hours, Desktop messages, sounds, hooks: Notify3SettingsScreen.kt.
            Notify3SettingsEntry()
            // Approvals and calls from Hermes: approvals3/Approvals3SettingsScreen.kt.
            dev.hermeskotlin.ui.approvals3.Approvals3SettingsEntry()
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_delivery)) {
            var installAsked by remember { mutableStateOf(false) }
            PluginInstallDialog(
                visible = installAsked,
                feature = stringResource(Res.string.settings_notifications_anywhere),
                what = stringResource(if (isDesktop) Res.string.plugin_notifications_what_desktop else Res.string.plugin_notifications_what),
                onDismiss = { installAsked = false },
            ) {
                installAsked = false
                d.onPushAnywhere(true)
            }
            if (d.pushAvailable) SwitchRow(
                title = stringResource(Res.string.settings_notifications_anywhere),
                detail = pushDetail(settings.pushAnywhere, d.push),
                checked = settings.pushAnywhere,
                // On installs code on the gateway: said first, done only once the user agrees.
                onCheckedChange = { on -> if (on) installAsked = true else d.onPushAnywhere(false) },
                icon = Lucide.Globe,
            )
            // Battery Saver, the ntfy server, a UnifiedPush distributor, quick replies: ConnectNotifySettings.kt.
            ConnectNotifyPushRows(settings, d.pushAvailable, onUpdate)
            // Whether Android may put the app to sleep in the background (reach/ReachDevice.kt).
            dev.hermeskotlin.ui.reach.ReachBatteryRow()
            val pushUpdate = d.push.update
            if (d.pushAvailable && settings.pushAnywhere && pushUpdate != null) {
                Divider()
                PluginUpdateRow(pushUpdate, d.onPushUpdate)
            }
            if (d.pushAvailable && settings.pushAnywhere && d.push.state == PushStatus.State.On) {
                Divider()
                ActionRow(
                    when (d.pushTest) {
                        true -> stringResource(Res.string.settings_push_test_sent)
                        false -> stringResource(Res.string.settings_push_test_failed)
                        null -> stringResource(Res.string.settings_push_test)
                    },
                    Lucide.Send,
                    d.onPushTest,
                )
            }
            // Scheduled-job results from local alarms: Port2ConnectLayoutSettings.kt.
            CronAlarmSettingsRow(settings, onUpdate)
            // Host health alerts, phone only and off by default (Ops4SettingsRows.kt).
            Ops4HostAlertsRows(settings, onUpdate)
            // The connector's push, which profiles notify, the push log, outside approvals: Push4Settings.kt.
            Push4SettingsEntry(settings)
        }
    }
}

// ---- Phone & devices, Shortcuts & automation ----

@Composable
private fun PhonePage(d: LunaSettingsDeps) {
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_phone)) {
            NavRow(
                title = stringResource(Res.string.settings_phone_tools),
                detail = phoneToolsSummary(d.settings),
                icon = Lucide.Smartphone,
                onClick = d.onOpenPhoneTools,
            )
            // The Hermes keyboard, the talk key, Run in Termux: SensitiveControlSettingsScreen.kt.
            SensitiveControlSettingsEntry(d.settings)
            // Texts and other apps' notifications for Hermes, with privacy filters: Messages4Settings.kt.
            Messages4SettingsEntry(d.settings)
            // The agent driving the screen, each session asked: PhoneControl4Settings.kt.
            PhoneControl4SettingsEntry(d.settings)
            // Anti-theft tools, armed with a code: AntiTheftSettings.kt (phonetools4).
            AntiTheftSettingsEntry(d.settings)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_wearables)) {
            NavRow(
                title = stringResource(Res.string.settings_connected_devices),
                detail = connectedDevicesSummary(d.settings),
                icon = Lucide.Watch,
                onClick = d.onOpenConnectedDevices,
            )
        }
    }
}

@Composable
private fun ShortcutsPage(d: LunaSettingsDeps) {
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_assistant)) {
            AssistantEntrySettingsRows(d.settings, d.gatewayUrl, d.onUpdate, d.assistantEntryChat, wakeRows = false)
            AssistantModelRow(d.settings, d.onUpdate)
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_ways_in)) {
            // The ways in for automations: AutomationEntrySettings.kt.
            AutomationEntrySettingsRows(d.settings, d.onUpdate)
            // Triggers, share actions, shortcuts, the assistant's gestures, Tasker events: EntryAutomation3SettingsScreen.kt.
            EntryAutomation3SettingsEntry(d.settings)
        }
    }
}

// ---- Privacy & security ----

@Composable
private fun PrivacyPage(d: LunaSettingsDeps) {
    val settings = d.settings
    LunaStack {
        if (!isDesktop) LunaGroup(stringResource(Res.string.luna_settings_group_lock)) {
            val canLock = deviceHasScreenLock()
            SwitchRow(
                title = stringResource(Res.string.settings_app_lock),
                detail = if (canLock || settings.appLock) {
                    stringResource(Res.string.settings_app_lock_detail)
                } else {
                    stringResource(Res.string.settings_app_lock_needs_screen_lock)
                },
                checked = settings.appLock,
                onCheckedChange = { on -> if (canLock || !on) d.onUpdate { it.copy(appLock = on) } },
                icon = Lucide.Lock,
            )
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_logins)) {
            // The gateway's vault for the profile the chats use: what the agent signs in to sites with.
            NavRow(
                title = stringResource(Res.string.settings_vault),
                detail = stringResource(Res.string.settings_vault_detail),
                icon = Lucide.KeyRound,
                onClick = d.onOpenVault,
            )
        }
    }
}

// ---- Backup & sync ----

@Composable
private fun BackupPage(d: LunaSettingsDeps) {
    val backup = d.backup
    LunaStack {
        LunaGroup(stringResource(Res.string.settings_section_backup)) {
            NavRow(
                title = stringResource(Res.string.backup_export_file),
                detail = stringResource(Res.string.backup_export_file_detail),
                icon = Lucide.Upload,
                onClick = backup.onExport,
            )
            Divider()
            NavRow(
                title = stringResource(Res.string.backup_import_file),
                detail = stringResource(Res.string.backup_import_file_detail),
                icon = Lucide.Download,
                onClick = backup.onImport,
            )
            Divider()
            NavRow(
                title = stringResource(Res.string.backup_to_gateway),
                detail = stringResource(Res.string.backup_to_gateway_detail, d.gatewayName),
                icon = Lucide.CloudUpload,
                onClick = backup.onBackUpToGateway,
            )
            Divider()
            NavRow(
                title = stringResource(Res.string.backup_from_gateway),
                detail = stringResource(Res.string.backup_from_gateway_detail, d.gatewayName),
                icon = Lucide.CloudDownload,
                onClick = backup.onRestoreFromGateway,
            )
            // Only while there's a restore to take back: until the next one.
            if (backup.canUndo) {
                var undoAsked by remember { mutableStateOf(false) }
                Divider()
                ActionRow(stringResource(Res.string.backup_undo_last), Lucide.Undo2) { undoAsked = true }
                Dialog(
                    visible = undoAsked,
                    onDismissRequest = { undoAsked = false },
                    title = stringResource(Res.string.backup_undo_title),
                    message = stringResource(Res.string.backup_undo_detail),
                    actions = {
                        Button(stringResource(Res.string.common_cancel), onClick = { undoAsked = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                        Button(
                            stringResource(Res.string.sessions_undo),
                            onClick = {
                                undoAsked = false
                                backup.onUndo()
                            },
                            size = ButtonSize.Small,
                        )
                    },
                )
            }
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_sync)) {
            // Settings sync through the gateway (AppDesktopSettings.kt).
            SettingsSyncRows(d.settings, d.onUpdate)
        }
    }
}

// ---- About Luna ----

@Composable
private fun AboutPage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaStack {
        LunaGroup(stringResource(Res.string.luna_settings_group_luna)) {
            if (isDesktop) {
                val description = stringResource(Res.string.desktop_product_description)
                if (settingShown(description)) {
                    Text(
                        description,
                        modifier = Modifier.padding(14.dp),
                        style = Theme[typography][dev.hermeskotlin.designsystem.body],
                        color = Theme[colors][textSecondary],
                    )
                    Divider()
                }
            }
            InfoRow(stringResource(Res.string.settings_app_version), LocalAppVersion.current ?: stringResource(Res.string.common_unknown))
            Divider()
            SwitchRow(
                title = stringResource(Res.string.settings_check_updates),
                detail = stringResource(Res.string.settings_check_updates_detail),
                checked = settings.checkForUpdates,
                onCheckedChange = { on -> onUpdate { it.copy(checkForUpdates = on) } },
                icon = Lucide.RefreshCw,
            )
            if (settingShown(stringResource(Res.string.settings_check_updates))) UpdateBanner(Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            // Release channel, Wi-Fi only, what's new, the crash collector (AppDesktopSettings.kt).
            AppDesktopUpdateRows(settings, onUpdate)
        }
        // Share diagnostics and the connection timing log (Ops4DiagnosticsRows.kt).
        LunaGroup(stringResource(Res.string.ops4_diag_group)) { Ops4DiagnosticsRows(settings, onUpdate) }
        LunaGroup(stringResource(Res.string.luna_settings_group_hermes)) {
            InfoRow(
                stringResource(Res.string.settings_gateway),
                d.info.version?.let { stringResource(Res.string.settings_hermes_version, it) }
                    ?: stringResource(Res.string.common_checking),
                alert = if (HermesVersion.isUnsupported(d.info.version)) stringResource(Res.string.hermes_unsupported_version) else null,
            )
            // Whether this Hermes has the skill about Luna, and Add it (agents4/LunaSkillOffer.kt).
            dev.hermeskotlin.ui.agents4.LunaSkillSettingsRows()
        }
        LunaGroup(stringResource(Res.string.luna_settings_group_community)) {
            val uriHandler = LocalUriHandler.current
            NavRow(
                title = stringResource(Res.string.settings_join_discord),
                detail = stringResource(Res.string.settings_join_discord_detail),
                icon = Lucide.MessagesSquare,
                onClick = { uriHandler.openUri(DISCORD_INVITE) },
            )
        }
        SupportSection(d.onOpenCredits)
        LunaGroup(null) {
            // The app Luna is built from, and its MIT notice (LunaUpstreamCredit.kt): last on the page.
            LunaUpstreamCredit()
        }
    }
}

// ---- Desktop ----

@Composable
private fun DesktopPage(d: LunaSettingsDeps) {
    val settings = d.settings
    val onUpdate = d.onUpdate
    LunaGroup(null) {
        d.desktopAgentCards()
        if (d.trayAvailable) {
            SwitchRow(
                title = stringResource(Res.string.settings_keep_running),
                detail = stringResource(Res.string.settings_keep_running_detail),
                checked = settings.closeToTray,
                onCheckedChange = { on -> onUpdate { it.copy(closeToTray = on) } },
                icon = Lucide.AppWindow,
            )
            Divider()
        }
        if (d.quickEntryAvailable) {
            SwitchRow(
                title = stringResource(Res.string.settings_quick_entry),
                detail = quickEntryDetail() +
                    // Windows gives a hotkey to one app at a time: say so rather than leave it on and silent.
                    if (settings.quickEntry && QuickEntryHotkey.taken) {
                        " " + stringResource(Res.string.settings_quick_entry_taken)
                    } else {
                        ""
                    },
                checked = settings.quickEntry,
                onCheckedChange = { on -> onUpdate { it.copy(quickEntry = on) } },
                icon = Lucide.Keyboard,
            )
            Divider()
        }
        // The count on the app's icon and middle-click paste (AppDesktopSettings.kt), each with a Divider after.
        AppDesktopDesktopRows(settings, onUpdate)
        // Hermes running commands on this computer, off by default (desktop4/LocalComputer4Chat.kt).
        dev.hermeskotlin.ui.desktop4.LocalComputer4SettingsRows(settings, onUpdate)
        Field(
            stringResource(Res.string.settings_zoom),
            detail = stringResource(
                Res.string.settings_zoom_detail,
                settings.zoom,
                keysLabel("Ctrl+="),
                keysLabel("Ctrl+-"),
                keysLabel("Ctrl+0"),
            ),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // The same steps as the keys take.
                // Each greys out at its end of the range, and 100% at 100%, rather than doing nothing.
                Button(stringResource(Res.string.settings_zoom_smaller), onClick = { onUpdate { it.copy(zoom = zoomAfter(Shortcut.ZoomOut, it.zoom) ?: it.zoom) } }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = zoomAfter(Shortcut.ZoomOut, settings.zoom) != null)
                Button(stringResource(Res.string.settings_zoom_reset), onClick = { onUpdate { it.copy(zoom = 100) } }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = settings.zoom != 100)
                Button(stringResource(Res.string.settings_zoom_bigger), onClick = { onUpdate { it.copy(zoom = zoomAfter(Shortcut.ZoomIn, it.zoom) ?: it.zoom) } }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, enabled = zoomAfter(Shortcut.ZoomIn, settings.zoom) != null)
            }
        }
    }
}
