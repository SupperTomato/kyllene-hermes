package dev.hermeskotlin.core.di

import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.BrowserSignIn
import dev.hermeskotlin.core.auth.SignInKeepAlive
import dev.hermeskotlin.core.auth.NativeTokens
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.auth.WebCookieJar
import dev.hermeskotlin.core.backup.BackupCodec
import dev.hermeskotlin.core.backup.BackupInstall
import dev.hermeskotlin.core.backup.GatewayBackups
import dev.hermeskotlin.core.backup.SettingsBackup
import dev.hermeskotlin.core.backup.appBackupSections
import dev.hermeskotlin.core.cache.OfflineCache
import dev.hermeskotlin.core.cache.OfflineDatabase
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.phone.AgentScreens
import dev.hermeskotlin.core.chat.BotReplyThreadJournal
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.chat.DraftStore
import dev.hermeskotlin.core.chat.SessionWatcher
import dev.hermeskotlin.core.chat.OfflineOutbox
import dev.hermeskotlin.core.sessions.ActiveSessions
import dev.hermeskotlin.core.sessions.SeenStore
import io.ktor.util.date.getTimeMillis
import dev.hermeskotlin.core.chat.LastChatStore
import dev.hermeskotlin.core.chat.ToolRiskStore
import dev.hermeskotlin.core.capabilities.CapabilitiesApi
import dev.hermeskotlin.core.capabilities.SkillsHubApi
import dev.hermeskotlin.core.plugins.NextPromptApi
import dev.hermeskotlin.core.plugins.PluginsApi
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.insights.InsightsApi
import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.AccessTokens
import dev.hermeskotlin.core.gateway.ConnectionCheck
import dev.hermeskotlin.core.gateway.GatewayEndpoints
import dev.hermeskotlin.core.gateway.GatewayFailover
import dev.hermeskotlin.core.gateway.GatewayProbe
import dev.hermeskotlin.core.gateway.LocalNetwork
import dev.hermeskotlin.core.gateway.ClientCertAliases
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.mtlsEngine
import dev.hermeskotlin.core.media.LinkPreviews
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.media.MediaSources
import dev.hermeskotlin.core.media.publicWebEngine
import dev.hermeskotlin.core.models.ModelsApi
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.push.NtfyClient
import dev.hermeskotlin.core.inbox.InboxLinks
import dev.hermeskotlin.core.inbox.InboxStore
import dev.hermeskotlin.core.push.PushApi
import dev.hermeskotlin.core.profiles.ProfilesApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.NotificationMutes
import dev.hermeskotlin.core.settings.startInstruction
import dev.hermeskotlin.core.rpc.openGatewaySocket
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.slash.SlashApi
import dev.hermeskotlin.core.update.SupportNotice
import dev.hermeskotlin.core.update.UpdateChecker
import dev.hermeskotlin.core.journey.JourneyApi
import dev.hermeskotlin.core.pet.PetApi
import dev.hermeskotlin.core.bots.BotChats
import dev.hermeskotlin.core.bots.BotHealth
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.projects.ProjectsApi
import dev.hermeskotlin.core.threads.ThreadsApi
import dev.hermeskotlin.core.threads.ThreadsRepository
import dev.hermeskotlin.core.vault.VaultApi
import dev.hermeskotlin.core.bots.SidebarModeStore
import dev.hermeskotlin.core.rooms.RoomLinks
import dev.hermeskotlin.core.rooms.RoomSeenStore
import dev.hermeskotlin.core.rooms.RoomsApi
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.GatewaySpeechStreams
import dev.hermeskotlin.core.voice.GatewayLiveTranscriptions
import dev.hermeskotlin.core.voice.LiveTranscriptions
import dev.hermeskotlin.core.voice.SpeechStreams
import dev.hermeskotlin.core.voice.engines.SpeechEngineLiveTranscriptions
import dev.hermeskotlin.core.voice.engines.SpeechEngineSpeechStreams
import dev.hermeskotlin.core.voice.engines.speechEngines
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module

private const val OUTSIDE_CLIENT = "outside"

/** The platform's file for the chat background a restore replaced, kept for its undo (a [dev.hermeskotlin.core.settings.BlobFile]). */
internal const val UNDO_WALLPAPER_FILE = "backup.undo.wallpaper"

/**
 * Platform bindings: a [dev.hermeskotlin.core.storage.KeyValueStore] implementation, the file behind the
 * [dev.hermeskotlin.core.settings.WallpaperStore], and what backups need of the device (its cipher, its name and
 * version, its checks, and the [UNDO_WALLPAPER_FILE]).
 */
expect val platformModule: Module

val coreModule = module {
    includes(dev.hermeskotlin.core.phone.access.phoneAccessCoreModule)
    // The proactive assistant: recaps, summaries, the brief, panels, mini-apps, ideas, goals (core/proactive).
    includes(dev.hermeskotlin.core.proactive.proactiveCoreModule)
    // Reaching the gateway: Android 17's local network, certificates, proxies, Tailscale, waking it (reach/ReachModule.kt).
    includes(dev.hermeskotlin.core.reach.reachModule(named(OUTSIDE_CLIENT)))
    // endpoints4: Hermes's OpenAI-compatible API server (:8642) as a second kind of connection (core/apiserver).
    includes(dev.hermeskotlin.core.apiserver.apiServerCoreModule)
    single { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single { PersistentCookiesStorage(get()) }
    single { WebCookieJar(get(), get(), get(), get()) }
    single { AccessTokens(get()) }
    single { NativeTokens(get()) }
    single { dev.hermeskotlin.core.auth.SessionTokens(get()) }
    // Sign-in extras: a reverse proxy's basic auth, the tailnet identity sign-in, pairing a computer (core/signin4).
    includes(dev.hermeskotlin.core.signin4.signin4CoreModule)
    single { dev.hermeskotlin.core.sessions.ChatFolders(get()) }
    single { dev.hermeskotlin.core.sessions.SessionActivityApi(get()) }
    single { dev.hermeskotlin.core.gateway.LanGatewaySearch(get(), localNetwork = get()) }
    single { ClientCertAliases() }
    // One engine for the REST calls and the /api/ws upgrade, presenting each gateway's client certificate.
    single { createHttpClient(engine = mtlsEngine(get(), get(), get()), cookies = get<PersistentCookiesStorage>(), access = get(), bearer = get(), sessionTokens = get(), gatewayHeaders = true, proxyLogins = get()) }
    single { GatewayProbe(get(), get()) }
    single {
        val client = get<HttpClient>()
        ConnectionCheck(get(), get(), openSocket = { url, ticket -> client.openGatewaySocket(url, ticket) })
    }
    single { AuthApi(get(), get(), get(), get()) }
    // Which account each gateway's session is, as the gateway says (live call transcripts).
    single { dev.hermeskotlin.core.auth.VerifiedAccounts(get()) { url -> get<AuthApi>().me(url) } }
    // The Android app holds itself up while the browser is in front; nothing needs to on the desktop.
    single { BrowserSignIn(get(), get(), getOrNull() ?: SignInKeepAlive.None) }
    single { GatewayRepository(get()) }
    // Each app view model keeps its own window of misses.
    factory { GatewayFailover() }
    single { SessionsApi(get()) }
    // Where a self-improvement review's changed files are (ReviewSummaryRow).
    single { dev.hermeskotlin.core.chat.ReviewFiles(get()) }
    single { CronApi(get()) }
    single { dev.hermeskotlin.core.composer3.Composer3Jobs(get(), get()) }
    single { dev.hermeskotlin.core.cron.CronAlarmWatcher(get(), get(), get(), get(), get()) }
    single { CapabilitiesApi(get()) }
    single { dev.hermeskotlin.core.uicards4.UiCardsSkillApi(get(), get()) }
    single { dev.hermeskotlin.core.uicards4.OpenUiApi(get()) }
    single { SkillsHubApi(get()) }
    single { PluginsApi(get()) }
    single { dev.hermeskotlin.core.plugins.GenUiApi(get()) }
    single { NextPromptApi(get(), get(), get()) }
    single { InsightsApi(get()) }
    single { dev.hermeskotlin.core.insights.UsageExtrasApi(get()) }
    single { dev.hermeskotlin.core.admin.ModelsAdminApi(get()) }
    single { MagpieApi(get(), get()) }
    single { ConfigApi(get()) }
    single { LastChatStore(get()) }
    single { AgentScreens() }
    single { DraftStore(get()) }
    single { ProfilesApi(get()) }
    single { ProfileStore(get()) }
    single { SettingsStore(get(), get()) }
    single {
        val client = get<HttpClient>()
        GatewayConnection(
            auth = get(),
            openSocket = { url, ticket -> client.openGatewaySocket(url, ticket) },
            scope = get(),
            network = get(),
            endpoints = GatewayEndpoints(get<LocalNetwork>()),
            localNetwork = get(),
        )
    }
    single { ToolRiskStore(get()) }
    single { OfflineCache(get<OfflineDatabase>().dao(), get()) { getTimeMillis() } }
    single { ActiveSessions(get(), get(), profiles = get()) }
    single { dev.hermeskotlin.core.plugins.TurnStatsApi(get()) }
    single { BotReplyThreadJournal(get()) }
    single {
        val stats: dev.hermeskotlin.core.plugins.TurnStatsApi = get()
        val settings: SettingsStore = get()
        ChatHost(
            get(), get(), get(), get(), get(), get(), active = get(),
            // Only while Settings › Reply timings from the gateway is on: a gateway without the plugin answers 404.
            turnStatsLookup = { url, id, profile ->
                if (settings.settings.value?.replyTimingsFromGateway != true) emptyList()
                else (stats.turns(url, id, profile) as? dev.hermeskotlin.core.network.ApiResult.Success)?.value.orEmpty()
            },
            projectBriefs = getOrNull(),
            replyThreadJournal = get(),
        ).also { it.approvals = get() }
    }
    single { dev.hermeskotlin.core.chat.ApprovalDecisionLog(get()) }
    single(createdAtStart = true) {
        val settings = get<SettingsStore>()
        AttentionTracker(get(), get(), get(), get(), backgroundEnabled = settings.settings.map { it?.backgroundWorkIndicators != false })
    }
    single(createdAtStart = true) { SessionWatcher(get(), get(), get(), get(), get()) }
    single(createdAtStart = true) { OfflineOutbox(get(), get(), get(), get(), get()).also { it.start() } }
    single { SeenStore(get()) { getTimeMillis() / 1000.0 } }
    single { ChatLinks() }
    single { ModelsApi(get()) }
    single { SlashApi(get()) }
    single { PetApi(get()) }
    single { BotsApi(get()) }
    single { ProjectsApi(get()) }
    single { dev.hermeskotlin.core.files.GatewayFolders(get(), get<ProjectsApi>()) }
    single { dev.hermeskotlin.core.chat.ChatOutputsLibrary(get()) }
    single { val projects = get<ProjectsApi>(); NotificationMutes(get(), get(), projects = { projects.projects(it) }) }
    single { ThreadsApi(get()) }
    single { VaultApi(get()) }
    single {
        val settings = get<SettingsStore>()
        ThreadsRepository(get(), get(), get(), get(), startInstruction = { settings.startInstruction() })
    }
    single { BotChats(get<BotsApi>()) }
    single { RoomsApi(get()) }
    single { RoomSeenStore(get()) }
    single { RoomLinks() }
    single {
        val bots = get<BotsApi>()
        BotHealth(get(), get(), get()) { bots.runtimeCheck(it) }
    }
    single { SidebarModeStore(get()) }
    single { JourneyApi(get()) }
    // Speech engines picked in Settings › Voice (SpeechEngines.kt): the gateway's own unless another is picked.
    // voice4: an OpenAI-compatible speech server, its address and key in the encrypted store (SpeechServer.kt).
    single { dev.hermeskotlin.core.voice.engines.SpeechServerCredentials(get()) }
    single { val koin = getKoin(); speechEngines(get(), getOrNull(), dev.hermeskotlin.core.voice.engines.SpeechServerSpeech { koin.getOrNull(named(OUTSIDE_CLIENT)) }, getOrNull()) }
    single { AudioApi(get(), get()) }
    // A live call's parallel tasks, each a chat of its own (LiveTaskChats.kt).
    single<dev.hermeskotlin.core.voice.LiveTaskChats> { dev.hermeskotlin.core.voice.GatewayLiveTaskChats(get(), get(), get(), get()) }
    single<SpeechStreams> { SpeechEngineSpeechStreams(GatewaySpeechStreams(get(), get()), get()) }
    single<LiveTranscriptions> { SpeechEngineLiveTranscriptions(GatewayLiveTranscriptions(get(), get()), get()) }
    single { dev.hermeskotlin.core.voice.DictationTidyApi(get()) }
    single { val koin = getKoin(); dev.hermeskotlin.core.livenotes.liveNotes(get(), get(), getOrNull()) { koin.getOrNull() } }
    // Outside requests (pictures from the web, GitHub) get a client without the gateway's cookies.
    single(named(OUTSIDE_CLIENT)) { createHttpClient() }
    single { MediaApi(get(), get(named(OUTSIDE_CLIENT))) }
    single {
        val jar = get<WebCookieJar>()
        MediaSources(get()) { url, gateway -> jar.sessionFor(url, gateway.value) }
    }
    // Previews fetch without a tap, so their client also refuses addresses on the user's own networks.
    single { LinkPreviews(createHttpClient(publicWebEngine())) }
    single { UpdateChecker(get(named(OUTSIDE_CLIENT)), get()) }
    // port3/app-desktop: crash reports only to the user's own collector; release notes; settings sync through the gateway.
    single { dev.hermeskotlin.core.crash.CrashSender(get(named(OUTSIDE_CLIENT))) }
    single { dev.hermeskotlin.core.update.WhatsNew(get(named(OUTSIDE_CLIENT)), get()) }
    single { dev.hermeskotlin.core.sync.gatewaySettingsSync(get(), get(), get(), get(), get(), get()).also { it.start(get()) } }
    single { SupportNotice(get(), get()) }
    // ntfy is someone else's server: never send it the gateway's cookies.
    single { NtfyClient(get(named(OUTSIDE_CLIENT))) }
    // Kanban alerts and their Reply (notify3/Notify3Kanban.kt).
    single { dev.hermeskotlin.core.notify3.Notify3KanbanApi(get()) }
    single { PushApi(get()) }
    single { InboxStore(get()) }
    single { InboxLinks() }
    single { BackupCodec(get()) }
    single { BackupInstall(get()) }
    single {
        val auth = get<AuthApi>()
        // An undo keeps a restored gateway that was signed in to since: only removing it in Gateways signs out of it.
        val sections = appBackupSections(get(), get(), get(), auth::hasStoredSession, get(), get(named(UNDO_WALLPAPER_FILE)))
        SettingsBackup(get(), sections, get(), get(), get(), get())
    }
    // Backups go to the gateway beside the chat's uploads, whose folder lookup they share.
    single { GatewayBackups(get(), get<SessionsApi>().uploads, get(), get(), get(), get()) }
    // A coding chat's pull request for reply-cards' card (core/replycards/PullRequestCards.kt).
    single { dev.hermeskotlin.core.replycards.ReplyCardsPrApi(get()) }
    // Approved reply formats handed to the kyllene-reply-cards plugin (core/replyformats/ReplyFormatsPluginApi.kt).
    single { dev.hermeskotlin.core.replyformats.ReplyFormatsPluginApi(get()) }
}
