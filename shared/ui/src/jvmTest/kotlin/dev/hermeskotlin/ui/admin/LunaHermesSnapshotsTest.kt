package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.hermeskotlin.core.capabilities.HubSkill
import dev.hermeskotlin.core.capabilities.McpServer
import dev.hermeskotlin.core.capabilities.McpTestResult
import dev.hermeskotlin.core.capabilities.Skill
import dev.hermeskotlin.core.capabilities.Toolset
import dev.hermeskotlin.core.config.ConfigEntry
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.models.SubscriptionAccount
import dev.hermeskotlin.core.models.SubscriptionUsage
import dev.hermeskotlin.core.models.SubscriptionWindow
import dev.hermeskotlin.core.plugins.DashboardPlugin
import dev.hermeskotlin.core.plugins.PluginTab
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.LocalLunaMotion
import dev.hermeskotlin.designsystem.components.SkyBackground
import dev.hermeskotlin.ui.ProvideAppLanguage
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import dev.hermeskotlin.ui.plugins.PluginsUiState
import dev.hermeskotlin.ui.plugins.PluginsView
import dev.hermeskotlin.ui.preview.PageSamples
import dev.hermeskotlin.ui.sessions.CapabilitiesActions
import dev.hermeskotlin.ui.sessions.CapabilitiesView
import dev.hermeskotlin.ui.sessions.CapabilityTab
import dev.hermeskotlin.ui.sessions.ConfigActions
import dev.hermeskotlin.ui.sessions.ConfigPlace
import dev.hermeskotlin.ui.sessions.ConfigView
import dev.hermeskotlin.ui.sessions.InsightsExtrasHost
import dev.hermeskotlin.ui.sessions.InsightsExtrasState
import dev.hermeskotlin.ui.sessions.InsightsView
import dev.hermeskotlin.ui.sessions.Loadable
import dev.hermeskotlin.ui.sessions.LocalInsightsExtras
import dev.hermeskotlin.ui.sessions.SkillsHubActions
import dev.hermeskotlin.ui.sessions.SkillsHubView
import dev.hermeskotlin.ui.sessions.SubscriptionUsageView
import dev.hermeskotlin.ui.sessions.YamlState
import dev.hermeskotlin.ui.skilltools.HubExtrasActions
import dev.hermeskotlin.ui.skilltools.rememberHubExtras
import kotlinx.serialization.json.JsonElement
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/** Hermes pages at 360 dp, with 280 dp French fixtures at 130% text in both themes. */
class LunaHermesSnapshotsTest {
    private val locale = Locale.getDefault()

    @AfterTest
    fun restoreLocale() { Locale.setDefault(locale) }

    private fun shoot(name: String, compact: Boolean = false, heightDp: Int = 880, content: @Composable () -> Unit) {
        for (dark in listOf(true, false)) {
            val file = magpieSnapshot("luna-hermes-$name-${if (dark) "night" else "dawn"}", widthDp = if (compact) 280 else 360, heightDp = heightDp, dark = dark) {
                ProvideAppLanguage(if (compact) "fr" else "en") {
                    CompositionLocalProvider(
                        LocalDensity provides Density(LocalDensity.current.density, if (compact) 1.3f else 1f),
                        LocalAccentPalette provides AccentPalette.Gold,
                        LocalLunaMotion provides false,
                    ) {
                        hermesTheme(AccentPalette.Gold, HermesLook.Default)(if (dark) MoonlightNight else MoonlightDawn) {
                            SkyBackground(Modifier.fillMaxSize()) { content() }
                        }
                    }
                }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun skillsAndTools() {
        shoot("capabilities") { CapabilitiesView(PageSamples.capabilities, remember { TextFieldState() }, NoCapabilities, onBack = {}) }
        shoot("capabilities-tools") { ToolsFixture() }
        shoot("capabilities-tools-compact", compact = true) { ToolsFixture() }
        shoot("capabilities-mcp-compact", compact = true) { McpFixture() }
        shoot("capabilities-compact", compact = true) { CapabilitiesView(PageSamples.capabilities, remember { TextFieldState() }, NoCapabilities, onBack = {}) }
        shoot("hub") { HubFixture() }
        shoot("hub-detail") { LunaHermesLook { SkillsHubView(PageSamples.skillsHubDetail, remember { TextFieldState() }, NoHub, onBack = {}, subtitle = "Demo profile") } }
        shoot("hub-compact", compact = true) { HubFixture() }
    }

    @Test
    fun config() {
        shoot("config") { ConfigView(PageSamples.config(), remember { TextFieldState() }, remember { TextFieldState() }, NoConfig, onBack = {}) }
        shoot("config-voice") { ConfigView(PageSamples.config("voice"), remember { TextFieldState() }, remember { TextFieldState() }, NoConfig, onBack = {}) }
        shoot("config-yaml", compact = true) { YamlFixture() }
    }

    @Test
    fun insightsAndUsage() {
        shoot("insights") { InsightsFixture() }
        shoot("insights-compact", compact = true) { InsightsFixture() }
        shoot("usage") { SubscriptionFixture() }
        shoot("usage-compact", compact = true) { SubscriptionFixture() }
    }

    @Test
    fun plugins() {
        shoot("plugins") { PluginsView(PluginsUiState(plugins = PageSamples.plugins), onBack = {}, onOpenPlugin = {}, onRetry = {}) }
        shoot("plugins-empty") { PluginsView(PluginsUiState(plugins = emptyList()), onBack = {}, onOpenPlugin = {}, onRetry = {}) }
        shoot("plugins-compact", compact = true) {
            PluginsView(PluginsUiState(plugins = listOf(LongPlugin)), onBack = {}, onOpenPlugin = {}, onRetry = {})
        }
    }

    @Test
    fun gatewayAdmin() {
        val koin = koinApplication { modules(module { single { GatewayRepository(InMemoryKeyValueStore()) } }) }
        try {
            shoot("admin") {
                KoinIsolatedContext(koin) {
                    GatewayAdminScreen(SavedGateway("https://gateway.fixture.example", name = "Demo gateway"), profile = null, onBack = {})
                }
            }
        } finally {
            koin.close()
        }
        shoot("admin-compact", compact = true) { AdminHubView(subtitle = "Passerelle de démonstration", onBack = {}, onOpen = {}) }
        WebhooksFixture().use { fixture ->
            shoot("admin-detail") { fixture.Page() }
            // Fit the whole scrollable subscription row and its actions into one image.
            shoot("admin-detail-compact", compact = true, heightDp = 1150) { fixture.Page() }
        }
        shoot("admin-loading") { AdminScaffold("Keys", onBack = {}, loading = true) { AdminLoading() } }
        shoot("header-compact", compact = true) { LongHeaderFixture() }
    }

    @Test
    fun everyAdminPartIsInOneHubGroup() {
        val grouped = AdminHubGroups.flatMap { it.second }
        assertEquals(AdminSection.entries.toSet(), grouped.toSet(), "a part missing from the hub's groups")
        assertEquals(grouped.size, grouped.toSet().size, "a part in two groups")
    }
}

@Composable
private fun HubFixture() {
    val extras = rememberHubExtras()
    LunaHermesLook {
        SkillsHubView(PageSamples.skillsHub, remember { TextFieldState() }, NoHub, onBack = {}, subtitle = "Demo profile",
            headerActions = { HubExtrasActions(extras) })
    }
}

@Composable
private fun ToolsFixture() {
    val state = PageSamples.capabilities.copy(
        tab = CapabilityTab.Tools,
        toolsets = Loadable(listOf(
            Toolset("search", "Search the demo catalogue", "Find documents in the workshop catalogue and read the descriptions attached to them.", enabled = true, tools = listOf("search")),
            Toolset("archive", "Workshop archive", "Find older workshop reports and shared workshop notes.", configured = false),
        )),
    )
    CapabilitiesView(state, remember { TextFieldState() }, NoCapabilities, onBack = {}, onToolsetSetup = {})
}

@Composable
private fun McpFixture() {
    val server = McpServer("Workshop catalogue", transport = "http", url = "https://catalogue.fixture.example/mcp")
    val state = PageSamples.capabilities.copy(
        tab = CapabilityTab.Mcp,
        servers = Loadable(listOf(server)),
        tests = mapOf(server.name to McpTestResult(error = "The demonstration service took too long to respond. Check that the workshop catalogue is running and try again.")),
    )
    CapabilitiesView(state, remember { TextFieldState() }, NoCapabilities, onBack = {})
}

@Composable
internal fun YamlFixture(actions: ConfigActions = NoConfig) {
    val loaded = "voice:\n  speed: 1.0\n"
    val state = PageSamples.config().copy(view = ConfigPlace.Yaml, yaml = YamlState(FixtureYamlPath, loading = false, loaded = loaded))
    val file = remember { TextFieldState(loaded.replace("1.0", "1.2")) }
    ConfigView(state, remember { TextFieldState() }, file, actions, onBack = {})
}

internal const val FixtureYamlPath = "/srv/gateway/profiles/atelier-de-demonstration/config.yaml"
internal const val FixtureProvider = "Sample provider for long-running analysis"

@Composable
private fun InsightsFixture() {
    val extras = remember {
        InsightsExtrasHost(InsightsExtrasState(), setAllProfiles = {}, updateSettings = {}, onOpenChat = null, exportCsv = {}, shareCard = {})
    }
    CompositionLocalProvider(LocalInsightsExtras provides extras) {
        InsightsView(PageSamples.insights(), onBack = {}, onSelectPeriod = {}, onRetry = {}, place = "Demo gateway")
    }
}

internal val LongPlugin = DashboardPlugin(
    name = "workshop-archive",
    label = "Catalogue des rapports de l’atelier de démonstration",
    description = "Consultez les rapports des ateliers, les résumés des sessions et les documents publiés par votre équipe dans un seul espace.",
    version = "1.4.0",
    tab = PluginTab("/workshop-archive"),
)

@Composable
internal fun SubscriptionFixture() {
    val daily = SubscriptionWindow("Daily", 12.0)
    val subscriptions = listOf(
        SubscriptionUsage("sample", emptyList(), name = FixtureProvider, accounts = listOf(
            SubscriptionAccount("Workshop", listOf(SubscriptionWindow("5-hour window", 38.0, FixtureNow + 5_400_000), SubscriptionWindow("Weekly", 64.0))),
            SubscriptionAccount("Research account", listOf(daily), limited = true, resetsAtMillis = FixtureNow + 10_800_000),
        )),
        SubscriptionUsage("other", listOf(daily), name = "Another provider"),
    )
    SubscriptionUsageView(subscriptions, "Demo gateway", onBack = {}, onRetry = {}, clock = FixtureClock, visible = false)
}

private const val FixtureNow = 1_800_000_000_000L
private val FixtureClock = object : Clock {
    override fun now() = Instant.fromEpochMilliseconds(FixtureNow)
}

private object NoCapabilities : CapabilitiesActions {
    override fun selectTab(tab: CapabilityTab) = Unit
    override fun refresh() = Unit
    override fun setSkillEnabled(skill: Skill, enabled: Boolean) = Unit
    override fun setToolsetEnabled(toolset: Toolset, enabled: Boolean) = Unit
    override fun setServerEnabled(server: McpServer, enabled: Boolean) = Unit
    override fun testServer(server: McpServer) = Unit
    override fun dismissMessage() = Unit
}

private object NoHub : SkillsHubActions {
    override fun refresh() = Unit
    override fun search(query: String) = Unit
    override fun open(skill: HubSkill) = Unit
    override fun closeDetail() = Unit
    override fun install(skill: HubSkill) = Unit
    override fun confirmInstall() = Unit
    override fun cancelConfirm() = Unit
    override fun uninstall(name: String) = Unit
    override fun updateAll() = Unit
    override fun dismissMessage() = Unit
}

internal object NoConfig : ConfigActions {
    override fun refresh() = Unit
    override fun open(view: ConfigPlace) = Unit
    override fun back() = false
    override fun set(entry: ConfigEntry, value: JsonElement) = Unit
    override fun confirmChange() = Unit
    override fun cancelChange() = Unit
    override fun saveYaml() = Unit
    override fun discardYaml() = Unit
    override fun keepEditing() = Unit
    override fun dismissMessage() = Unit
}
