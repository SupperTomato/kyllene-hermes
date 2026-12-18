package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.runComposeUiTest
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.HermesTheme
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The search's index is what the pages draw: every switch a page shows is in it under that page, no row is on two
 * of the pages Settings draws, and the rows of every old section of the long page are found somewhere.
 */
@OptIn(ExperimentalTestApi::class)
class LunaSettingsRegistryTest {
    /** Settings with the switches on that show more rows under them. */
    private val opened = AppSettings(
        dictation = true,
        otherChatsAlerts = true,
        suggestedReplies = true,
        wakePhrase = true,
        pushAnywhere = true,
        sidebarModeSwitch = false,
    )

    @Test
    fun everyRowAPageDrawsIsIndexedOnceUnderThatPage() = runComposeUiTest {
        val recorder = LunaSettingsRecorder()
        var page by mutableStateOf<LunaSettingsPage?>(null)
        setContent {
            HermesTheme(ColorScheme.Light) {
                Box {
                    LunaSettingsIndex(recorder, lunaSettingsSearchedPages()) { p ->
                        LunaSettingsPageBody(p, LunaSettingsDeps(opened, pushAvailable = true), onOpen = {})
                    }
                    page?.let { p ->
                        key(p) {
                            SettingsView(opened, GatewayInfo(), "https://fixture.example", {}, {}, {}, {}, pushAvailable = true, startPage = p)
                        }
                    }
                }
            }
        }
        waitForIdle()
        val rows = recorder.rows()
        assertTrue(rows.size > 60, "the index has ${rows.size} rows")

        // No row is on two of the pages Settings draws (the pages of their own may repeat their link's name).
        val drawn = rows.filter { !it.first.overlay }
        val twice = drawn.groupBy { it.second }.mapValues { (_, at) -> at.map { it.first }.distinct() }.filterValues { it.size > 1 }
        assertTrue(twice.isEmpty(), "rows on two pages: $twice")

        // Every switch on a page is in the index under that page: none is drawn without telling the search.
        for (p in LunaSettingsPage.drawn.filter(::lunaSettingsPageShown)) {
            runOnIdle { page = p }
            waitForIdle()
            val indexed = recorder.rows().filter { it.first == p }.map { it.second }.toSet()
            val switches = onAllNodes(isToggleable()).fetchSemanticsNodes().mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            }
            val missing = switches.filter { it !in indexed }
            assertTrue(missing.isEmpty(), "$p draws switches the search doesn't know: $missing")
        }
    }

    @Test
    fun theRowsOfEveryOldSectionAreFound() = runComposeUiTest {
        val recorder = LunaSettingsRecorder()
        var expected = emptyList<String>()
        setContent {
            HermesTheme(ColorScheme.Dark) {
                expected = DESKTOP_ROWS.map { stringResource(it) }
                LunaSettingsIndex(recorder, lunaSettingsSearchedPages()) { p ->
                    LunaSettingsPageBody(p, LunaSettingsDeps(opened, pushAvailable = true, trayAvailable = true, quickEntryAvailable = true), onOpen = {})
                }
            }
        }
        waitForIdle()
        val titles = recorder.rows().map { it.second }.toSet()
        val lost = expected.filter { it !in titles }
        assertEquals(emptyList(), lost, "rows the new pages lost")
    }

    @Test
    fun searchRanksTitlesBeforeCaptionsAndListsARowOnce() {
        fun entry(page: LunaSettingsPage, vararg texts: String) = LunaSettingsEntry().apply {
            this.page = page
            this.texts = texts.toList()
        }
        val entries = listOf(
            entry(LunaSettingsPage.ChatsReading, "Wrap code lines", "Long lines in code blocks wrap"),
            entry(LunaSettingsPage.ChatsReading, "Show reasoning", "The model’s thinking, folded"),
            entry(LunaSettingsPage.ChatsReading, "Show reasoning", "The model’s thinking, folded"),
            entry(LunaSettingsPage.Appearance, "Theme", "Light, dark or the system’s"),
        )
        val hits = lunaSettingsSearch(entries, "code")
        assertEquals(listOf("Wrap code lines"), hits.map { it.title })
        // By a caption's word too, after the titles; the same row on the same page once.
        val model = lunaSettingsSearch(entries, "model's")
        assertEquals(listOf(LunaSettingsHit("Show reasoning", LunaSettingsPage.ChatsReading, inTitle = false)), model)
        assertEquals(emptyList(), lunaSettingsSearch(entries, "  "))
    }

    private companion object {
        /** A row from each section of the old long page and each feature's row group that a desktop shows. */
        val DESKTOP_ROWS: List<StringResource> = listOf(
            // Account and Connection
            Res.string.settings_switch_gateway, Res.string.settings_sign_out, Res.string.common_check_connection, Res.string.reach_doctor_title,
            // Appearance and Accessibility
            Res.string.settings_theme, Res.string.settings_accent, Res.string.settings_pure_black, Res.string.settings_glow,
            Res.string.settings_text_size, Res.string.settings_language, Res.string.settings_chat_background,
            Res.string.settings_sidebar_switch, Res.string.settings_sidebar_view, Res.string.settings_sidebar_pages,
            Res.string.settings_projects_as_list, Res.string.settings_opaque_composer,
            // Chat and its row groups
            Res.string.settings_running_send, Res.string.settings_start_instruction, Res.string.settings_use_last_project,
            Res.string.settings_show_reasoning, Res.string.settings_show_tool_activity, Res.string.settings_show_usage,
            Res.string.settings_message_timestamps, Res.string.settings_wrap_code, Res.string.settings_show_pet,
            Res.string.settings_link_previews, Res.string.settings_suggested_replies, Res.string.gwadmin_prompt_history,
            Res.string.models_usage_length_title, Res.string.proactive_settings_recap, Res.string.composer3_settings_triggers,
            Res.string.settings_show_routines, Res.string.port2_settings_prompt_rail, Res.string.chats3_settings_tabs,
            Res.string.markdown3_settings_footnotes, Res.string.screenuse_setting, Res.string.rcards_settings_choices,
            Res.string.files3_settings_url, Res.string.settings_offline_outbox,
            // Desktop
            Res.string.settings_keep_running, Res.string.settings_quick_entry, Res.string.settings_zoom, Res.string.appdesk_dock_badge,
            // Notifications
            Res.string.settings_notify_requests, Res.string.settings_notify_replies, Res.string.settings_alerts_other_chats,
            Res.string.settings_banner_other_chats, Res.string.notify3_more_settings, Res.string.approvals3_settings_title,
            Res.string.settings_notifications_anywhere,
            // Privacy, Backup, About
            Res.string.settings_vault, Res.string.backup_export_file, Res.string.backup_from_gateway,
            Res.string.settings_app_version, Res.string.settings_check_updates, Res.string.settings_join_discord,
            Res.string.settings_support_star, Res.string.settings_gateway,
            // Pages of their own
            Res.string.notify3_automations,
        )
    }
}
