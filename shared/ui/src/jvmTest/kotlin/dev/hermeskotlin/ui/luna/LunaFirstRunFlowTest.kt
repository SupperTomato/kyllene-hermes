package dev.hermeskotlin.ui.luna

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composeunstyled.Text
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.BrowserSignIn
import dev.hermeskotlin.core.auth.LoopbackReceiver
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.backup.*
import dev.hermeskotlin.core.bots.BotChats
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.chat.LastChatStore
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.push.PushApi
import dev.hermeskotlin.core.push.PushSetup
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.ui.AppViewModel
import dev.hermeskotlin.ui.AppViewModelTest
import dev.hermeskotlin.ui.Route
import dev.hermeskotlin.ui.backup.BackupOps
import dev.hermeskotlin.ui.backup.BackupViewModel
import dev.hermeskotlin.ui.connect.ConnectScreen
import dev.hermeskotlin.ui.connect.ConnectViewModel
import dev.hermeskotlin.ui.connect.rememberLunaFirstRun
import dev.hermeskotlin.ui.signin.SignInScreen
import dev.hermeskotlin.ui.signin.SignInViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals

/** Drives the actual Connect, Backup and SignIn callbacks with an in-memory gateway and synthetic responses. */
@OptIn(ExperimentalTestApi::class)
class LunaFirstRunFlowTest {
    @Test
    fun aRestoredGatewayGoesStraightToChatsAfterPasswordSignIn() = flow {
        click("Get started")
        awaitText("Find your Hermes")
        // Feed the system picker's callback without opening a native file dialog.
        runOnIdle { backup.openFile(byteArrayOf(1)) }
        click("Restore")
        click("Done")
        waitUntil(timeoutMillis = 5_000) { app.route.value is Route.SignIn }
        assertEquals(Route.SignIn(gateway), app.route.value)
        signIn()
        assertSignedIntoChats("after a restore")
    }

    @Test
    fun connectingForTheFirstTimeOffersTheOptionalFinalStep() = flow {
        click("Get started")
        awaitText("Find your Hermes")
        enterGateway()
        signIn()
        awaitText("Try Talk")
        click("Go to my chats")
        awaitText("Chats route")
        assertEquals(gateway.url, (app.route.value as Route.Chat).gateway.url)
    }

    @Test
    fun reselectingASavedGatewayWhileAddingUsesRegularSignIn() = flow {
        click("Get started")
        awaitText("Find your Hermes")
        saveGateway()
        runOnIdle { app.addGateway() }
        waitUntil(timeoutMillis = 5_000) { (app.route.value as? Route.Connect)?.canCancel == true }
        enterGateway()
        assertEquals(Route.SignIn(gateway, adding = true), app.route.value)
        signIn()
        assertSignedIntoChats("when a saved gateway was reselected")
    }

    @Test
    fun openingAnExternalSetupLinkLeavesTheWelcomeFlow() = flow {
        click("Get started")
        awaitText("Find your Hermes")
        runOnIdle { ConnectLinkInbox.offer(ConnectLink(gateway.url)) }
        click("Continue to sign in")
        waitUntil(timeoutMillis = 5_000) { app.route.value is Route.SignIn }
        signIn()
        assertSignedIntoChats("after an external setup link")
    }

    @Test
    fun tearingDownTheRouteHostDiscardsTheAbandonedWelcomeFlow() = flow {
        click("Get started")
        awaitText("Find your Hermes")
        runOnIdle { showRoutes = false }
        waitUntil(timeoutMillis = 5_000) { !hasVisibleText("Find your Hermes") }
        runOnIdle { showRoutes = true }
        awaitText("Get started")
    }

    private fun flow(block: Fixture.() -> Unit) = runSkikoComposeUiTest(size = Size(440f, 960f)) {
        val fixture = Fixture(this)
        try {
            setContent {
                if (fixture.showRoutes) hermesTheme(AccentPalette.Gold)(ColorScheme.Dark) {
                    val route by fixture.app.route.collectAsStateWithLifecycle()
                    val firstRun = rememberLunaFirstRun(route)
                    when (val current = route) {
                        Route.Loading -> Unit
                        is Route.Connect -> ConnectScreen(
                            onContinue = fixture.app::onGatewayChosen,
                            onCancel = if (current.canCancel) fixture.app::cancelAddGateway else null,
                            onBackupRestored = fixture.app::onBackupRestored,
                            viewModel = fixture.connect,
                            backup = fixture.backup,
                            firstRun = firstRun,
                        )
                        is Route.SignIn -> SignInScreen(
                            gateway = current.gateway,
                            notice = null,
                            onSignedIn = { fixture.app.onSignedIn(current.gateway) },
                            onChangeGateway = { fixture.app.back() },
                            viewModel = fixture.signIn,
                            firstRun = firstRun.includes(current),
                        )
                        is Route.Chat -> Text("Chats route")
                    }
                }
            }
            fixture.block()
        } finally {
            runOnIdle { fixture.close() }
        }
    }

    private class Fixture(ui: ComposeUiTest) : ComposeUiTest by ui {
        var showRoutes by mutableStateOf(true)
        val gateway = SavedGateway("https://gateway.example")
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val store = InMemoryKeyValueStore()
        private val gateways = GatewayRepository(store)
        private val cookies = PersistentCookiesStorage(store)
        private val client = createHttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/status" -> respond(
                    """{"version":"0.31.2","auth_required":true,"gateway_running":true,"auth_providers":["basic"]}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                "/auth/password-login" -> respond("{}", headers = headersOf(HttpHeaders.SetCookie, "hermes_session_at=fixture; Path=/"))
                "/api/auth/ws-ticket" -> awaitCancellation()
                else -> respond("", HttpStatusCode.ServiceUnavailable)
            }
        }, cookies)
        private val auth = AuthApi(client, cookies)
        private val probe = GatewayProbe(client)
        private val access = AccessTokens(store)
        private val certs = ClientCertAliases()
        private val connection = GatewayConnection(auth, openSocket = { _, _ -> error("No socket in this fixture") }, scope = scope)
        private val sessions = SessionsApi(client)
        private val host = ChatHost(connection, sessions, scope)
        private val settings = SettingsStore(store, scope)
        private val bots = BotsApi(connection)
        private val push = PushSetup(PushApi(connection), AppViewModelTest.NoPushKeys, connection, gateways, settings, scope) { "Fixture" }
        private val links = ChatLinks()
        val app = AppViewModel(gateways, auth, connection, LastChatStore(store), host, ProfileStore(store), links, BotChats(bots), push,
            access, settings, sessions, bots, certs = certs)
        val connect = ConnectViewModel(probe, access, certs, gateways)
        val signIn = SignInViewModel(auth, probe, BrowserSignIn(auth, LoopbackReceiver { error("No browser in this fixture") }))
        val backup = BackupViewModel(GatewayBackup(gateways, gateway))

        init {
            startKoin { modules(module {
                single<KeyValueStore> { store }
                single { push }
                single { links }
            }) }
        }

        fun close() {
            ConnectLinkInbox.take()
            app.viewModelScope.cancel()
            connect.viewModelScope.cancel()
            signIn.viewModelScope.cancel()
            backup.viewModelScope.cancel()
            scope.cancel()
            client.close()
            stopKoin()
        }

        fun hasVisibleText(label: String) = onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()

        fun awaitText(label: String) {
            waitUntil(timeoutMillis = 5_000) { hasVisibleText(label) }
            onNodeWithText(label).assertIsDisplayed()
        }

        fun click(label: String) {
            val action = (hasText(label) or hasContentDescription(label)) and hasClickAction()
            waitUntil(conditionDescription = "$label action exists", timeoutMillis = 5_000) { onAllNodes(action).fetchSemanticsNodes().isNotEmpty() }
            val node = onNode(action)
            if (!node.isDisplayed()) node.performScrollTo()
            node.performClick()
        }

        fun saveGateway() = kotlinx.coroutines.runBlocking { gateways.save(gateway) }

        fun enterGateway() {
            runOnIdle { connect.url.setTextAndPlaceCursorAtEnd(gateway.url) }
            click("Test connection")
            click("Continue to sign in")
            waitUntil(timeoutMillis = 5_000) { app.route.value is Route.SignIn }
        }

        fun assertSignedIntoChats(context: String) {
            waitUntil(timeoutMillis = 5_000) { hasVisibleText("Chats route") || hasVisibleText("Try Talk") }
            assertEquals(gateway, (app.route.value as? Route.Chat)?.gateway, "Password sign-in should open Chats directly $context")
        }

        fun signIn() {
            runOnIdle {
                signIn.username.setTextAndPlaceCursorAtEnd("fixture-user")
                signIn.password.setTextAndPlaceCursorAtEnd("fixture-password")
            }
            click("Sign in")
        }
    }

    private class GatewayBackup(private val gateways: GatewayRepository, private val gateway: SavedGateway) : BackupOps {
        private val header = BackupHeader(appVersion = "1.0", platform = "desktop", device = "Fixture", installId = "fixture", createdAt = "2026-01-01T00:00:00Z")
        override val canUndo = MutableStateFlow(false)
        override suspend fun readHeader(bytes: ByteArray) = BackupResult.Success(header)
        override suspend fun preview(bytes: ByteArray, passphrase: String?) = BackupResult.Success(
            BackupPreview(header, mapOf(GatewaysSection.ID to SectionPreview(changes = 1, added = listOf(gateway.url)))),
        )
        override suspend fun restore(bytes: ByteArray, passphrase: String?, chosen: Set<String>): BackupResult<RestoreSummary> {
            gateways.save(gateway)
            return BackupResult.Success(RestoreSummary(mapOf(GatewaysSection.ID to 1)))
        }
        override suspend fun exportSections() = error("No export in this fixture")
        override suspend fun export(include: Set<String>, passphrase: String?) = error("No export in this fixture")
        override suspend fun undo() = error("No undo in this fixture")
        override suspend fun list(gateway: GatewayUrl) = error("No gateway backup list in this fixture")
        override suspend fun upload(gateway: GatewayUrl, bytes: ByteArray, name: String) = error("No upload in this fixture")
        override suspend fun download(gateway: GatewayUrl, path: String) = error("No download in this fixture")
        override suspend fun delete(gateway: GatewayUrl, path: String) = error("No delete in this fixture")
        override suspend fun rememberOffered(gateway: GatewayUrl) = Unit
    }
}
