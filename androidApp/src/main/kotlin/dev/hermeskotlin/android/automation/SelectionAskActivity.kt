package dev.hermeskotlin.android.automation

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.notify.OutOfSight
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.DraftStart
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.automation.SELECTION_ASK_MAX
import dev.hermeskotlin.ui.automation.SelectionAskSheet
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.util.Locale

/**
 * "Ask Hermes" in any app's text-selection menu (`android.intent.action.PROCESS_TEXT`, after storm546's
 * hermes-companion-app AskActivity): a small picker over that app offers Explain, Summarise, Translate, Reply, Fix
 * grammar, Rewrite, or a question of the user's own; the pick opens a new chat in Herald and sends it (the question
 * waits in the composer). Only while Settings › Phone › Ask Hermes in the selection menu is on (AutomationEntryPoints):
 * off, Herald isn't in the menu at all.
 */
class SelectionAskActivity : ComponentActivity(), OutOfSight {
    private val settings: SettingsStore by inject()
    private val links: ChatLinks by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.take(SELECTION_ASK_MAX)
        if (selected.isNullOrBlank()) return finish()
        lifecycleScope.launch { if (!automationAllows(settings) { it.automationSelectionMenu }) finish() }
        // The phone's language as it names itself, for Translate: "Deutsch", "français".
        val language = Locale.getDefault().let { it.getDisplayLanguage(it) }
        setContent {
            SelectionAskSheet(
                selected = selected,
                language = language,
                onPick = { prompt, send -> ask(prompt, send) },
                onDismiss = ::finish,
            )
        }
    }

    /** A new chat in Herald with [prompt]: sent at once when [send], else waiting in the composer with the keyboard up. */
    private fun ask(prompt: String, send: Boolean) {
        links.newChat(ComposeDraft(text = prompt, start = if (send) DraftStart.Send else DraftStart.Typing))
        startActivity(Intent(this, HeraldActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
