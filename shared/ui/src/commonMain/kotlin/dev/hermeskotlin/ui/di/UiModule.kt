package dev.hermeskotlin.ui.di

import dev.hermeskotlin.ui.bots.SideChatsViewModel
import dev.hermeskotlin.ui.magpie.MagpieViewModel
import dev.hermeskotlin.core.di.coreModule
import dev.hermeskotlin.core.di.platformModule
import dev.hermeskotlin.core.voice.DeviceLock
import dev.hermeskotlin.ui.AppViewModel
import dev.hermeskotlin.ui.backup.BackupViewModel
import dev.hermeskotlin.ui.backup.EngineBackupOps
import dev.hermeskotlin.ui.bots.BotsViewModel
import dev.hermeskotlin.ui.chat.ChatViewModel
import dev.hermeskotlin.ui.voice.VoiceListening
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.chat.ReplySpeakerSource
import dev.hermeskotlin.ui.connect.ConnectViewModel
import dev.hermeskotlin.ui.sessions.InsightsExtrasViewModel
import dev.hermeskotlin.ui.sessions.CapabilitiesViewModel
import dev.hermeskotlin.ui.sessions.SkillsHubViewModel
import dev.hermeskotlin.ui.sessions.ConfigViewModel
import dev.hermeskotlin.ui.plugins.PluginsViewModel
import dev.hermeskotlin.ui.sessions.InsightsViewModel
import dev.hermeskotlin.ui.inbox.InboxViewModel
import dev.hermeskotlin.core.inbox.InboxNotices
import dev.hermeskotlin.core.inbox.NoInboxNotices
import dev.hermeskotlin.ui.sessions.ScheduledViewModel
import dev.hermeskotlin.ui.rooms.RoomsViewModel
import dev.hermeskotlin.ui.sessions.OtherChatsViewModel
import dev.hermeskotlin.ui.sessions.SessionsViewModel
import dev.hermeskotlin.ui.settings.PhoneToolsViewModel
import dev.hermeskotlin.ui.settings.SettingsViewModel
import dev.hermeskotlin.ui.settings.VaultViewModel
import dev.hermeskotlin.ui.signin.SignInViewModel
import dev.hermeskotlin.core.phone.NoWatchedPlaces
import dev.hermeskotlin.core.phone.WatchedPlaces
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

val uiModule = module {
    includes(dev.hermeskotlin.ui.skilltools.skillToolsUiModule)
    // How every screen's voice listens: the gateway's live words and this device's listening settings.
    single { VoiceListening(getOrNull(), get<SettingsStore>().settings) }
    viewModelOf(::AppViewModel)
    viewModelOf(::ConnectViewModel)
    viewModelOf(::SignInViewModel)
    viewModelOf(::SessionsViewModel)
    // Handed the sidebar's list view model, whose list it reads.
    viewModel { params -> OtherChatsViewModel(params.get(), get(), get(), get()) }
    viewModelOf(::BotsViewModel)
    viewModelOf(::RoomsViewModel)
    viewModelOf(::SideChatsViewModel)
    viewModelOf(::ScheduledViewModel)
    viewModel { InboxViewModel(get(), get(), get(), get(), get(), get(), getOrNull<InboxNotices>() ?: NoInboxNotices) }
    viewModelOf(::CapabilitiesViewModel)
    viewModelOf(::SkillsHubViewModel)
    viewModelOf(::ConfigViewModel)
    viewModelOf(::PluginsViewModel)
    viewModelOf(::InsightsViewModel)
    viewModelOf(::InsightsExtrasViewModel)
    viewModelOf(::MagpieViewModel)
    // Spelled out: past 22 parameters viewModelOf has no overload, and the last two are optional.
    viewModel {
        ChatViewModel(
            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
            seen = getOrNull(),
            threads = getOrNull(),
            linkPreviews = get(),
            readAloudVoices = getOrNull(),
            // Only Android says whether the phone is locked.
            deviceLock = getOrNull() ?: DeviceLock.None,
            nextPromptApi = get(),
            readAloudKeepAlive = getOrNull(),
            magpie = getOrNull(),
            mediaSources = getOrNull(),
            promptHistory = getOrNull(),
            liveTranscripts = getOrNull(),
        )
    }
    // A chat in a window of its own (the desktop's Open in new window), with the host it's handed: the app's one
    // host holds only the main window's chat.
    viewModel(named(CHAT_WINDOW)) { params ->
        ChatViewModel(
            get(), params.get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
            seen = getOrNull(),
            threads = getOrNull(),
            linkPreviews = get(),
            readAloudVoices = getOrNull(),
            deviceLock = getOrNull() ?: DeviceLock.None,
            nextPromptApi = get(),
            readAloudKeepAlive = getOrNull(),
            magpie = getOrNull(),
            promptHistory = getOrNull(),
            liveTranscripts = getOrNull(),
        )
    }
    viewModelOf(::SettingsViewModel)
    viewModelOf(::VaultViewModel)
    viewModel { BackupViewModel(EngineBackupOps(get(), get(), get())) }
    single { ReplySpeakerSource() }
    // Watched places are the platform's; one without them shows none.
    viewModel { PhoneToolsViewModel(get(), get(), getOrNull<WatchedPlaces>() ?: NoWatchedPlaces) }
    viewModel { dev.hermeskotlin.ui.settings.PhoneAccessViewModel(get(), get(), get(), get(), get(), get(), getOrNull(), getOrNull(), getOrNull(), getOrNull()) }
}

/** The [ChatViewModel] of a chat in its own window, made with that window's `ChatHost` as its parameter. */
const val CHAT_WINDOW = "chat-window"

/** Every shared module, in dependency order. */
val sharedModules = listOf(platformModule, coreModule, uiModule, dev.hermeskotlin.ui.admin.gatewayAdminModule, dev.hermeskotlin.ui.terminal.terminalModule, dev.hermeskotlin.core.chats3.chats3CoreModule, dev.hermeskotlin.ui.memorybots.memoryBotsUiModule, dev.hermeskotlin.core.approvals3.approvals3CoreModule, dev.hermeskotlin.core.files.filesAttachmentsModule, dev.hermeskotlin.core.roomsbots.roomsBotsCoreModule, dev.hermeskotlin.core.appearance3.appearance3Module, dev.hermeskotlin.core.botscreen.botScreenCoreModule, dev.hermeskotlin.ui.botscreen.botScreenUiModule, dev.hermeskotlin.core.chatlist4.chatList4CoreModule, dev.hermeskotlin.core.transport.transports4CoreModule, dev.hermeskotlin.ui.files4.files4UiModule, dev.hermeskotlin.core.ops4.ops4CoreModule, dev.hermeskotlin.ui.agents4.agents4UiModule, dev.hermeskotlin.core.chatextras4.chatextras4CoreModule, dev.hermeskotlin.core.push4.push4CoreModule, dev.hermeskotlin.core.chatnav4.chatNav4CoreModule, dev.hermeskotlin.ui.voice.spoken4ListeningModule, dev.hermeskotlin.core.composer4.composer4CoreModule, dev.hermeskotlin.core.desktop4.desktop4CoreModule, dev.hermeskotlin.ui.gitreview4.gitReview4UiModule)
