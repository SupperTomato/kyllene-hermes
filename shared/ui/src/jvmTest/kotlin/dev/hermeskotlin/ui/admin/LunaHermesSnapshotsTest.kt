package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Stethoscope
import dev.hermeskotlin.core.capabilities.HubSkill
import dev.hermeskotlin.core.capabilities.McpServer
import dev.hermeskotlin.core.capabilities.Skill
import dev.hermeskotlin.core.capabilities.Toolset
import dev.hermeskotlin.core.config.ConfigEntry
import dev.hermeskotlin.core.models.SubscriptionUsage
import dev.hermeskotlin.core.models.SubscriptionWindow
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.SkyBackground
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
import dev.hermeskotlin.ui.sessions.InsightsView
import dev.hermeskotlin.ui.sessions.SkillsHubActions
import dev.hermeskotlin.ui.sessions.SkillsHubView
import dev.hermeskotlin.ui.sessions.SubscriptionUsageView
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Luna's Hermes pages (Skills & tools, Plugins, Config, Insights & usage, gateway admin) drawn at the phone's 360x880
 * in Night and Dawn, from the preview samples, to `shared/ui/build/magpie-snapshots/luna-hermes-*.png`.
 */
class LunaHermesSnapshotsTest {

    private fun shoot(name: String, content: @Composable () -> Unit) {
        for (dark in listOf(true, false)) {
            val file = magpieSnapshot("luna-hermes-$name-${if (dark) "night" else "dawn"}", widthDp = 360, heightDp = 880, dark = dark) {
                SkyBackground(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) { content() } }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun skillsAndTools() {
        shoot("capabilities") { CapabilitiesView(PageSamples.capabilities, remember { TextFieldState() }, NoCapabilities, onBack = {}) }
        shoot("capabilities-tools") { CapabilitiesView(PageSamples.capabilities.copy(tab = CapabilityTab.Tools), remember { TextFieldState() }, NoCapabilities, onBack = {}) }
        shoot("hub") { LunaHermesLook { SkillsHubView(PageSamples.skillsHub, remember { TextFieldState() }, NoHub, onBack = {}, subtitle = "Installs into default") } }
        shoot("hub-detail") { LunaHermesLook { SkillsHubView(PageSamples.skillsHubDetail, remember { TextFieldState() }, NoHub, onBack = {}, subtitle = "Installs into default") } }
    }

    @Test
    fun config() {
        shoot("config") { ConfigView(PageSamples.config(), remember { TextFieldState() }, remember { TextFieldState() }, NoConfig, onBack = {}) }
        shoot("config-voice") { ConfigView(PageSamples.config("voice"), remember { TextFieldState() }, remember { TextFieldState() }, NoConfig, onBack = {}) }
    }

    @Test
    fun insightsAndUsage() {
        shoot("insights") { InsightsView(PageSamples.insights(), onBack = {}, onSelectPeriod = {}, onRetry = {}, place = "homelab") }
        shoot("usage") {
            val usage = listOf(
                SubscriptionUsage("sample", listOf(SubscriptionWindow("5-hour window", 38.0), SubscriptionWindow("Weekly", 64.0)), name = "Sample provider"),
                SubscriptionUsage("other", listOf(SubscriptionWindow("Daily", 12.0)), name = "Another provider"),
            )
            SubscriptionUsageView(usage, "homelab", onBack = {}, onRetry = {})
        }
    }

    @Test
    fun plugins() {
        shoot("plugins") { PluginsView(PluginsUiState(plugins = PageSamples.plugins), onBack = {}, onOpenPlugin = {}, onRetry = {}) }
        shoot("plugins-empty") { PluginsView(PluginsUiState(plugins = emptyList()), onBack = {}, onOpenPlugin = {}, onRetry = {}) }
    }

    @Test
    fun gatewayAdmin() {
        shoot("admin") { AdminHubView(subtitle = "homelab", onBack = {}, onOpen = {}) }
        // A detail page as the admin pages build them: values in a card, then a card of actions.
        shoot("admin-detail") {
            AdminScaffold("Maintenance", onBack = {}, onRefresh = {}) {
                AdminHint("Hermes on gateway.fixture.example, read a moment ago.")
                Section("Status") {
                    AdminValueRow("Hermes version", "0.9.4 · 1a2b3c4")
                    Divider()
                    AdminValueRow("Host", "Linux · 6.8 · x86_64")
                    Divider()
                    AdminValueRow("Memory", "3.1 GB / 16 GB")
                    Divider()
                    AdminValueRow("Disk", "212 GB / 238 GB")
                }
                Section("Keys") {
                    AdminItemRow("OPENROUTER_API_KEY", "Set · sk-…4f2a", icon = Lucide.KeyRound)
                    Divider()
                    AdminItemRow("TAVILY_API_KEY", "Not set", icon = Lucide.KeyRound)
                }
                Section("Gateway") {
                    AdminButtons {
                        Button("Restart", onClick = {}, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RotateCcw)
                        Button("Doctor", onClick = {}, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Stethoscope)
                        Button("Back up", onClick = {}, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Archive)
                    }
                }
            }
        }
        shoot("admin-loading") { AdminScaffold("Keys", onBack = {}, loading = true) { AdminLoading() } }
    }

    @Test
    fun everyAdminPartIsInOneHubGroup() {
        val grouped = AdminHubGroups.flatMap { it.second }
        assertEquals(AdminSection.entries.toSet(), grouped.toSet(), "a part missing from the hub's groups")
        assertEquals(grouped.size, grouped.toSet().size, "a part in two groups")
    }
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

private object NoConfig : ConfigActions {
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
