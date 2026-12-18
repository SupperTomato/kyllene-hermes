package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import dev.hermeskotlin.core.admin.CliExecApi
import dev.hermeskotlin.core.admin.WebhooksApi
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.plugins.DashboardPlugin
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.ui.ProvideAppLanguage
import dev.hermeskotlin.ui.plugins.PluginsUiState
import dev.hermeskotlin.ui.plugins.PluginsView
import dev.hermeskotlin.ui.sessions.ConfigActions
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.encodedPath
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LunaHermesPhoneLayoutTest {
    private val locale = Locale.getDefault()

    @AfterTest
    fun restoreLocale() { Locale.setDefault(locale) }

    @Test
    fun hubDescriptionsStayReadableAndOpenTheirPages() = phone {
        var opened: AdminSection? = null
        setPhoneContent { AdminHubView("Demo gateway", onBack = {}, onOpen = { opened = it }) }
        val console = "Lancer des commandes hermes sur la passerelle : status, doctor, logs et plus."
        val files = "Les dossiers de l’ordinateur de la passerelle : envoyer, nouveau dossier, renommer, déplacer, supprimer"
        assertTrue(textLayout(console).lineCount > 2)
        assertTrue(textLayout(files).lineCount > 2)
        onNodeWithText(files).assertHasClickAction().performScrollTo().performClick()
        runOnIdle { assertEquals(AdminSection.Files, opened) }
    }

    @Test
    fun longTitleAndCaptionKeepTheirWidthAndActionsWrapBelow() = phone {
        setPhoneContent { LongHeaderFixture() }
        assertTrue(textLayout(LongHeaderTitle).lineCount > 1)
        assertTrue(textLayout(LongHeaderCaption).lineCount > 3)
        assertEquals(2, textLayout(LongFirstAction).lineCount)
        assertEquals(2, textLayout(LongSecondAction).lineCount)
        assertBelow(LongFirstAction, LongHeaderCaption)
        assertBelow(LongSecondAction, LongFirstAction)
    }

    @Test
    fun yamlSaveBelowPathStillRequiresConfirmation() = phone {
        var saves = 0
        val actions = object : ConfigActions by NoConfig {
            override fun saveYaml() { saves++ }
        }
        setPhoneContent { YamlFixture(actions) }
        assertTrue(textLayout(FixtureYamlPath).lineCount > 1)
        textLayout("Enregistrer")
        assertBelow("Enregistrer", FixtureYamlPath)
        onNodeWithText("Enregistrer").performClick()
        runOnIdle { assertEquals(0, saves) }
        textLayout("Remplacer config.yaml ?")
        onNodeWithText("Remplacer").performClick()
        runOnIdle { assertEquals(1, saves) }
    }

    @Test
    fun realAdminButtonsWrapAndKeepFullLabels() {
        WebhooksFixture().use { fixture ->
            phone {
                setPhoneContent { fixture.Page() }
                val test = "Envoyer un test"
                val rotate = "Nouveau secret"
                val delete = "Supprimer"
                assertEquals(2, textLayout("Ajouter un abonnement").lineCount)
                textLayout(test)
                textLayout(rotate)
                textLayout(delete)
                assertBelow(rotate, test)
                onNodeWithText(delete).assertHasClickAction().performScrollTo().performClick()
                waitUntil { onAllNodesWithText("Supprimer ${WebhooksFixture.Route} ?").fetchSemanticsNodes().isNotEmpty() }
            }
        }
    }

    @Test
    fun subscriptionProviderAndAccountLabelsWrapWithoutLosingText() = phone {
        setPhoneContent { SubscriptionFixture() }
        assertTrue(textLayout(FixtureProvider).lineCount > 1)
        textLayout("Research account")
    }

    @Test
    fun pluginCardsShowTheFullDescriptionAndStillOpenThePlugin() = phone {
        var opened: DashboardPlugin? = null
        setPhoneContent {
            PluginsView(PluginsUiState(plugins = listOf(LongPlugin)), onBack = {}, onOpenPlugin = { opened = it }, onRetry = {})
        }
        assertTrue(textLayout(LongPlugin.label).lineCount > 1)
        assertTrue(textLayout(LongPlugin.description).lineCount > 2)
        onNodeWithText(LongPlugin.label).assertHasClickAction().performClick()
        runOnIdle { assertEquals(LongPlugin, opened) }
    }

    private fun phone(block: ComposeUiTest.() -> Unit) {
        runSkikoComposeUiTest(size = Size(280f, 880f), density = PhoneDensity) { block() }
    }

    private fun ComposeUiTest.setPhoneContent(content: @Composable () -> Unit) {
        setContent {
            ProvideAppLanguage("fr") {
                CompositionLocalProvider(LocalDesktopLayout provides false, LocalDensity provides PhoneDensity) {
                    hermesTheme(AccentPalette.Gold, HermesLook.Default)(MoonlightDawn) { content() }
                }
            }
        }
    }

    private fun ComposeUiTest.textLayout(text: String): TextLayoutResult {
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size == 1 }
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().also { layout ->
            val lastLine = layout.lineCount - 1
            val details = "$text (size=${layout.size}, lines=${layout.lineCount}, font=${layout.layoutInput.density.fontScale})"
            assertFalse(layout.isLineEllipsized(lastLine), "Ellipsized label: $details")
            assertEquals(text.length, layout.getLineEnd(lastLine, visibleEnd = true), "Missing text: $details")
            // Skia reports fractional line bounds; Compose reports the measured size in integer pixels.
            assertTrue(layout.getLineBottom(lastLine) <= layout.size.height + 1f,
                "Text bottom ${layout.getLineBottom(lastLine)} exceeds $details")
            for (line in 0..lastLine) {
                val width = layout.getLineRight(line) - layout.getLineLeft(line)
                assertTrue(width <= layout.size.width + 1f, "Text line $line is $width px wide: $details")
            }
        }
    }

    private fun ComposeUiTest.assertBelow(lower: String, upper: String) {
        val lowerNode = onNodeWithText(lower, useUnmergedTree = true).fetchSemanticsNode()
        val upperNode = onNodeWithText(upper, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(lowerNode.positionInRoot.y >= upperNode.positionInRoot.y + upperNode.size.height, "$lower should be below $upper")
    }
}

private val PhoneDensity = Density(1f, fontScale = 1.3f)

private const val LongHeaderTitle = "Administration des services et des modèles de démonstration"
private const val LongHeaderCaption = "Les modifications de configuration du profil de démonstration sont disponibles ici après la prochaine connexion du client."
private const val LongFirstAction = "Vérifier les mises à jour de configuration"
private const val LongSecondAction = "Importer du catalogue de démonstration"

@Composable
internal fun LongHeaderFixture() {
    Column(Modifier.fillMaxSize()) {
        LunaHermesBar(LongHeaderTitle, onBack = {}, subtitle = LongHeaderCaption, labelledActions = {
            Button(LongFirstAction, onClick = {}, size = ButtonSize.Small)
            Button(LongSecondAction, onClick = {}, size = ButtonSize.Small)
        })
    }
}

/** The admin destination reads an invented reply from a local mock engine. */
internal class WebhooksFixture : AutoCloseable {
    private val gateway = GatewayUrl.parse("https://gateway.fixture.example")
    private val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
    private val client = createHttpClient(MockEngine { request ->
        check(request.method == HttpMethod.Get && request.url.encodedPath == "/api/webhooks")
        respond(
            """{"enabled":true,"subscriptions":[{"name":"$Route","description":"Prepare a short summary for the demonstration workshop whenever a new sample request arrives.","events":["workshop.ready"],"url":"https://gateway.fixture.example/webhooks/$Route","enabled":true}]}""",
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
        )
    }, cookies)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val connection = GatewayConnection(AuthApi(client, cookies), { _, _ -> error("Unexpected socket") }, scope)

    @Composable
    fun Page() {
        val model = remember { WebhooksViewModel(WebhooksApi(client), CliExecApi(connection), diagnostics = null) }
        WebhooksPage(gateway, "Demo profile", onBack = {}, onSessionExpired = {}, model = model)
    }

    override fun close() {
        scope.cancel()
        client.close()
    }

    companion object {
        const val Route = "workshop-digest"
    }
}
