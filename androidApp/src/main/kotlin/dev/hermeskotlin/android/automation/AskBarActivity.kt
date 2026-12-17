package dev.hermeskotlin.android.automation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.android.notify.OutOfSight
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.ReadAloudKeepAlive
import dev.hermeskotlin.ui.assistant.AssistantPanel
import dev.hermeskotlin.ui.assistant.AssistantPanelModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject

/**
 * The ask bar on demand, for automations (after Flexingg's hermes-mobile AskActivity): the assistant panel over the
 * current app, opened by an intent any app may send — Tasker, Bixby Routines, adb — while Settings › Phone › Ask bar for
 * other apps is on (AutomationEntryPoints). It may open, prefill and listen, never send: a send is always the user's
 * tap, and what it hears waits in the field.
 *
 * The contract (keep it stable):
 * - action `dev.hermeskotlin.action.ASK` ([ACTION_ASK]), category DEFAULT, to this app's package;
 * - extra `mode`: `text` (the default: the keyboard) or `voice` (listen on open); anything else is `text`, so a typo
 *   opens a usable bar, not a listening microphone;
 * - extra `text`: what the field starts with.
 *
 * e.g. `adb shell am start -a dev.hermeskotlin.action.ASK -p <package> --es mode voice --es text "Remind me"`.
 */
class AskBarActivity : ComponentActivity(), OutOfSight {
    private val settings: SettingsStore by inject()
    private val visibility: AppVisibility by inject()
    private val microphone = mutableStateOf(false)
    private var model: AssistantPanelModel? = null
    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphone.value = granted
        // Listening again, as the assistant does once the microphone is allowed.
        if (granted) model?.resume()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val panel = AssistantPanelModel(
            get(), get(), get(), get(), get(), get(), get(), get(), get(),
            settings = settings,
            deviceDictation = get<DeviceDictation>(),
            bots = get<BotsApi>(),
            profileRoster = get(),
            readAloudKeepAlive = get<ReadAloudKeepAlive>(),
            ui = Dispatchers.Main.immediate,
        )
        model = panel
        microphone.value = microphoneAllowed()
        setContent {
            AssistantPanel(
                model = panel,
                microphoneAllowed = microphone.value,
                onOpenHerald = ::openInHerald,
                onAllowMicrophone = { microphonePermission.launch(Manifest.permission.RECORD_AUDIO) },
                // No screen is shared from here: the bar isn't the phone's assistant.
                onOpenScreenSettings = {},
                onClose = ::finish,
            )
        }
        open(intent, fresh = savedInstanceState == null)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent, fresh = true)
    }

    /** Checks the switch, then starts the bar as [intent] asks; a rotation ([fresh] false) keeps what's there. */
    private fun open(intent: Intent, fresh: Boolean) {
        lifecycleScope.launch {
            if (!automationAllows(settings) { it.automationAskBar }) return@launch finish()
            if (!fresh) return@launch
            val request = askBarRequest(intent.getStringExtra(EXTRA_MODE), intent.getStringExtra(EXTRA_TEXT))
            val panel = model ?: return@launch
            panel.listenOnShow = request.listen
            // What it hears waits in the field: an automation started the listening, so sending takes a tap.
            panel.holdNextSpoken = request.listen
            panel.begin(expectText = false, expectScreenshot = false)
            if (request.text.isNotEmpty()) panel.composer.setTextAndPlaceCursorAtEnd(request.text)
        }
    }

    override fun onStart() {
        super.onStart()
        visibility.assistantShown(true)
    }

    override fun onStop() {
        super.onStop()
        visibility.assistantShown(false)
        model?.voice?.cancelDictation()
        model?.stopSpeaking()
        // Gone from sight is closed, as the assistant panel is.
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        model?.close()
        model = null
        super.onDestroy()
    }

    private fun microphoneAllowed() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Herald, on the bar's chat once it has one. */
    private fun openInHerald(storedSessionId: String?) {
        val intent = Intent(this, HeraldActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        storedSessionId?.let { intent.putExtra(ChatNotifications.EXTRA_OPEN_SESSION, it) }
        startActivity(intent)
        finish()
    }

    companion object {
        const val ACTION_ASK = "dev.hermeskotlin.action.ASK"
        const val EXTRA_MODE = "mode"
        const val EXTRA_TEXT = "text"
    }
}

/** What an ask-bar intent asks for: [text] in the field, and whether to [listen] on open. */
data class AskBarRequest(val text: String, val listen: Boolean)

/** Reads an ask-bar intent's extras: only `voice` listens; the text is kept as given, up to a page. */
fun askBarRequest(mode: String?, text: String?): AskBarRequest =
    AskBarRequest(text = text?.take(ASK_BAR_MAX_TEXT)?.takeIf { it.isNotBlank() }.orEmpty(), listen = mode?.trim()?.lowercase() == "voice")

private const val ASK_BAR_MAX_TEXT = 4_000
