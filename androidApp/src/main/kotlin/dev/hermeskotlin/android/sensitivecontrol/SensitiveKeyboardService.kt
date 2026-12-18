package dev.hermeskotlin.android.sensitivecontrol

import android.Manifest
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.automation.AutomationExit
import dev.hermeskotlin.core.automation.AutomationPrompt
import dev.hermeskotlin.core.automation.AutomationPromptRunner
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.chineseScriptLanguage
import dev.hermeskotlin.core.voice.dictationLanguageFor
import dev.hermeskotlin.ui.sensitivecontrol.SENSITIVE_TRANSFORM_MAX_CHARS
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveFieldKind
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveKeyboardAllows
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveKeyboardDictation
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveTransform
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveFieldKind
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveKeyboardAllows
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveKeyboardAudioGoesToGateway
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveKeyboardSpoken
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveTransformPrompt
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveTransformResults
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.VoiceController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.Koin
import org.koin.core.context.GlobalContext

/**
 * The Hermes keyboard (R3-20-1, after aide-hermes' AideInputMethodService; reimplemented, the fork has no licence): an
 * Android keyboard that is a bar, not a full key layout. Its mic dictates into the field of any app through the app's own
 * dictation (the engine, clean-up and vocabulary Settings › Voice picks, as the chat's composer does), and its transforms
 * send the field's text, or the selected part, to Hermes as one turn and offer the result to put back.
 *
 * It never logs, keeps or sends what is typed: the text is read only when a transform is tapped (the first one asks
 * first) and goes nowhere else. In a password field it does nothing; where the app asked keyboards not to learn, only the
 * phone's own recognizer and no transform; in an address field, no transform ([sensitiveKeyboardAllows]). Its component
 * is disabled until Settings › Phone › Sensitive powers › Hermes keyboard is on, and Android asks the person to turn it on
 * in its keyboard list as well.
 */
class SensitiveKeyboardService : InputMethodService(), SensitiveKeyboardActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val koin: Koin? get() = GlobalContext.getOrNull()
    private val settings: AppSettings get() = koin?.getOrNull<SettingsStore>()?.settings?.value ?: AppSettings()

    /** The app's dictation, made once per keyboard: the same engine, clean-up and vocabulary as the chat's mic. */
    private val voice: VoiceController? by lazy {
        runCatching {
            koin?.let { k -> VoiceController(k.get(), k.get(), k.get(), scope, k.get<CoroutineScope>(), deviceDictation = k.getOrNull()) }
                // A recording whose upload failed isn't kept for the chat composer's Retry strip: it was said into another app.
                ?.also { it.dictationClips = null }
        }.getOrNull()
    }
    private val phoneRecognizer: DeviceDictation? get() = runCatching { koin?.getOrNull<DeviceDictation>()?.takeIf { it.available() } }.getOrNull()

    private var view: SensitiveKeyboardView? = null
    private var kind = SensitiveFieldKind.Password
    private var allows = SensitiveKeyboardAllows(SensitiveKeyboardDictation.Off, transforms = false)

    /** The phone-only dictation running (private fields), and whether its words are an instruction, not text. */
    private var phoneJob: Job? = null
    private var listeningFor: Listening = Listening.Text
    private var transformJob: Job? = null
    private var stateJob: Job? = null

    /** What's just before the cursor when dictation started, to space its words from it. */
    private var before: String? = null

    private enum class Listening { Text, Instruction }

    override fun onCreateInputView(): View {
        val v = SensitiveKeyboardView(this, this)
        view = v
        stateJob?.cancel()
        stateJob = voice?.let { controller -> scope.launch { controller.dictation.collect { showDictation(it) } } }
        refresh()
        return v
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        kind = info?.let { sensitiveFieldKind(it.inputType, it.imeOptions) } ?: SensitiveFieldKind.Password
        allows = sensitiveKeyboardAllows(kind, phoneRecognizer != null)
        if (!settings.sensitiveControl.keyboard) allows = SensitiveKeyboardAllows(SensitiveKeyboardDictation.Off, transforms = false)
        view?.hidePanel()
        refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopEverything()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        stopEverything()
        stateJob?.cancel()
        scope.cancel()
        view = null
        super.onDestroy()
    }

    /** The field is left: nothing listens, nothing waits, nothing of it is kept. */
    private fun stopEverything() {
        voice?.cancelDictation()
        phoneJob?.cancel()
        phoneJob = null
        transformJob?.cancel()
        transformJob = null
        listeningFor = Listening.Text
        view?.hidePanel()
    }

    // The status line: what this field allows and where dictation's audio goes.
    private fun refresh() {
        val v = view ?: return
        val engine = settings.dictationEngine
        val said = when {
            !settings.sensitiveControl.keyboard -> getString(R.string.sc_ime_turned_off)
            kind == SensitiveFieldKind.Password -> getString(R.string.sc_ime_password)
            kind == SensitiveFieldKind.NoLearning -> getString(if (allows.dictation == SensitiveKeyboardDictation.Off) R.string.sc_ime_private_off else R.string.sc_ime_private)
            sensitiveKeyboardAudioGoesToGateway(allows.dictation, engine) ->
                getString(if (allows.transforms) R.string.sc_ime_where_gateway else R.string.sc_ime_where_gateway_address)
            else -> getString(if (allows.transforms) R.string.sc_ime_where_phone else R.string.sc_ime_where_phone_address)
        }
        v.setStatus(said)
        v.setTransforms(allows.transforms)
        showDictation(voice?.dictation?.value ?: DictationState())
    }

    private fun showDictation(state: DictationState) {
        val v = view ?: return
        val busy = state.recording || phoneJob?.isActive == true
        val label = when {
            busy -> getString(R.string.sc_ime_stop)
            state.transcribing -> getString(R.string.sc_ime_writing)
            else -> getString(R.string.sc_ime_mic)
        }
        v.setMic(allows.dictation != SensitiveKeyboardDictation.Off, label)
        state.error?.let { error ->
            v.setStatus(error)
            voice?.dismissDictationError()
        }
    }

    // Keys.

    override fun nextKeyboard() {
        val switched = runCatching {
            if (Build.VERSION.SDK_INT >= 28) {
                switchToNextInputMethod(false)
            } else {
                @Suppress("DEPRECATION")
                getSystemService(InputMethodManager::class.java).switchToNextInputMethod(window?.window?.attributes?.token, false)
            }
        }.getOrDefault(false)
        if (!switched) pickKeyboard()
    }

    override fun pickKeyboard() {
        runCatching { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
    }

    override fun space() {
        currentInputConnection?.commitText(" ", 1)
    }

    override fun delete() {
        val ic = currentInputConnection ?: return
        if (!ic.getSelectedText(0).isNullOrEmpty()) {
            ic.commitText("", 1)
        } else if (Build.VERSION.SDK_INT >= 24) {
            ic.deleteSurroundingTextInCodePoints(1, 0)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    override fun deleteWord() {
        val ic = currentInputConnection ?: return
        val back = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        val trimmed = back.trimEnd()
        val start = trimmed.indexOfLast { it.isWhitespace() } + 1
        ic.deleteSurroundingText(back.length - start, 0)
    }

    override fun enter() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    // Dictation.

    override fun mic() = listen(Listening.Text)

    override fun sayInstruction() {
        if (!allows.transforms) return
        listen(Listening.Instruction)
    }

    private fun listen(purpose: Listening) {
        val v = view ?: return
        if (allows.dictation == SensitiveKeyboardDictation.Off) return
        // Already listening: the tap finishes it.
        val controller = voice
        if (controller != null && controller.dictation.value.recording) return controller.finishDictation()
        phoneJob?.takeIf { it.isActive }?.let {
            phoneRecognizer?.finish()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            v.setStatus(getString(R.string.sc_ime_no_mic))
            return
        }
        listeningFor = purpose
        before = currentInputConnection?.getTextBeforeCursor(1, 0)?.toString()
        if (purpose == Listening.Instruction) v.showPanel(getString(R.string.sc_ime_say_hint), listOf(getString(R.string.sc_ime_cancel) to ::stopEverything))
        val prefs = settings
        val language = chineseScriptLanguage(dictationLanguageFor(prefs.dictationLanguage)?.tag, prefs.dictation3.chineseScript)
        if (allows.dictation == SensitiveKeyboardDictation.PhoneOnly) return listenOnPhone(language)
        controller ?: return
        scope.launch {
            val k = koin ?: return@launch
            val saved = runCatching { k.get<GatewayRepository>().current() }.getOrNull()
            if (saved == null) {
                view?.setStatus(getString(R.string.sc_ime_signed_out))
                return@launch
            }
            val gateway = saved.gatewayUrl
            val profile = runCatching { k.get<ProfileStore>().get(gateway) }.getOrNull()
            controller.startDictation(
                gateway, profile, prefs.dictationEngine, language,
                onPartial = ::partial,
                onCancelled = ::clearPartial,
                onText = ::heard,
            )
            showDictation(controller.dictation.value)
        }
    }

    /** A private field: the phone's own recognizer only, never the gateway, and no clean-up that could keep anything. */
    private fun listenOnPhone(language: String?) {
        val device = phoneRecognizer ?: return
        phoneJob = scope.launch {
            try {
                showDictation(DictationState(recording = true))
                val words = device.listen(language, onPartial = ::partial).trim()
                if (words.isEmpty()) clearPartial() else heard(words)
            } catch (e: CancellationException) {
                clearPartial()
                throw e
            } catch (_: Exception) {
                clearPartial()
                view?.setStatus(getString(R.string.sc_ime_no_recognizer))
            } finally {
                phoneJob = null
                showDictation(voice?.dictation?.value ?: DictationState())
            }
        }
        showDictation(DictationState(recording = true))
    }

    private fun partial(words: String) {
        if (listeningFor == Listening.Instruction) {
            view?.showPanel(words, listOf(getString(R.string.sc_ime_cancel) to ::stopEverything))
            return
        }
        currentInputConnection?.setComposingText(sensitiveKeyboardSpoken(before, words), 1)
    }

    private fun clearPartial() {
        if (listeningFor == Listening.Instruction) {
            view?.hidePanel()
            listeningFor = Listening.Text
            return
        }
        currentInputConnection?.let { ic ->
            ic.setComposingText("", 1)
            ic.finishComposingText()
        }
    }

    private fun heard(words: String) {
        if (listeningFor == Listening.Instruction) {
            listeningFor = Listening.Text
            transform(SensitiveTransform.Spoken, instruction = words)
            return
        }
        // Replaces the words shown as they were said.
        currentInputConnection?.commitText(sensitiveKeyboardSpoken(before, words), 1)
    }

    // Transforms.

    override fun transform(transform: SensitiveTransform) = transform(transform, instruction = null)

    private fun transform(transform: SensitiveTransform, instruction: String?) {
        val v = view ?: return
        if (!allows.transforms || !settings.sensitiveControl.keyboard) return
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)?.toString()?.takeIf { it.isNotBlank() }
        val source = selected ?: fieldText(ic)
        if (source.isBlank()) return v.showPanel(getString(R.string.sc_ime_empty), listOf(getString(R.string.sc_ime_close) to v::hidePanel))
        if (source.length > SENSITIVE_TRANSFORM_MAX_CHARS) {
            return v.showPanel(getString(R.string.sc_ime_too_long, SENSITIVE_TRANSFORM_MAX_CHARS), listOf(getString(R.string.sc_ime_close) to v::hidePanel))
        }
        val prompt = sensitiveTransformPrompt(transform, source, settings.sensitiveControl.keyboardTranslateTo, instruction) ?: return
        val go = { ask(transform, prompt, selectionOnly = selected != null) }
        if (settings.sensitiveControl.keyboardTransformsAgreed) return go()
        // The first transform asks: the field's text leaves the phone, and it's a paid turn.
        v.showPanel(
            getString(R.string.sc_ime_confirm),
            listOf(
                getString(R.string.sc_ime_send) to {
                    koin?.getOrNull<SettingsStore>()?.update { it.copy(sensitiveControl = it.sensitiveControl.copy(keyboardTransformsAgreed = true)) }
                    go()
                },
                getString(R.string.sc_ime_cancel) to v::hidePanel,
            ),
        )
    }

    private fun ask(transform: SensitiveTransform, prompt: String, selectionOnly: Boolean) {
        val v = view ?: return
        val k = koin ?: return
        transformJob?.cancel()
        v.showPanel(getString(R.string.sc_ime_asking), listOf(getString(R.string.sc_ime_cancel) to ::stopEverything))
        transformJob = scope.launch {
            val result = try {
                val runner = AutomationPromptRunner(k.get(), k.get(), k.get(), k.get(), k.get(), k.get(), k.get())
                withContext(Dispatchers.Default) { runner.run(AutomationPrompt(prompt, timeoutMs = TRANSFORM_TIMEOUT_MS)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (result == null || result.exit != AutomationExit.Ok) {
                v.showPanel(result?.text ?: getString(R.string.sc_ime_failed), listOf(getString(R.string.sc_ime_close) to v::hidePanel))
                return@launch
            }
            val choices = sensitiveTransformResults(transform, result.text)
            if (choices.isEmpty()) {
                v.showPanel(getString(R.string.sc_ime_nothing_back), listOf(getString(R.string.sc_ime_close) to v::hidePanel))
                return@launch
            }
            if (transform == SensitiveTransform.Replies) {
                v.showPanel(
                    choices.mapIndexed { i, reply -> "${i + 1}. $reply" }.joinToString("\n"),
                    choices.mapIndexed { i, reply -> getString(R.string.sc_ime_use, i + 1) to { insert(reply) } } +
                        (getString(R.string.sc_ime_close) to v::hidePanel),
                )
                return@launch
            }
            val text = choices.first()
            v.showPanel(
                text,
                listOf(
                    getString(R.string.sc_ime_replace) to { replace(text, selectionOnly) },
                    getString(R.string.sc_ime_insert) to { insert(text) },
                    getString(R.string.sc_ime_close) to v::hidePanel,
                ),
            )
        }
    }

    /** The field's whole text, read only for a transform the person tapped. */
    private fun fieldText(ic: InputConnection): String {
        val extracted = runCatching { ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = SENSITIVE_TRANSFORM_MAX_CHARS + 1 }, 0) }.getOrNull()
        extracted?.text?.let { return it.toString() }
        val head = ic.getTextBeforeCursor(SENSITIVE_TRANSFORM_MAX_CHARS + 1, 0)?.toString().orEmpty()
        val tail = ic.getTextAfterCursor(SENSITIVE_TRANSFORM_MAX_CHARS + 1, 0)?.toString().orEmpty()
        return head + tail
    }

    private fun replace(text: String, selectionOnly: Boolean) {
        val ic = currentInputConnection ?: return
        view?.hidePanel()
        if (selectionOnly && !ic.getSelectedText(0).isNullOrEmpty()) {
            ic.commitText(text, 1)
            return
        }
        ic.beginBatchEdit()
        try {
            val extracted = runCatching { ic.getExtractedText(ExtractedTextRequest(), 0) }.getOrNull()
            val whole = extracted?.text
            if (whole != null) {
                ic.setSelection(extracted.startOffset, extracted.startOffset + whole.length)
                ic.commitText(text, 1)
            } else {
                val head = ic.getTextBeforeCursor(SENSITIVE_TRANSFORM_MAX_CHARS + 1, 0)?.length ?: 0
                val tail = ic.getTextAfterCursor(SENSITIVE_TRANSFORM_MAX_CHARS + 1, 0)?.length ?: 0
                ic.deleteSurroundingText(head, tail)
                ic.commitText(text, 1)
            }
        } finally {
            ic.endBatchEdit()
        }
    }

    private fun insert(text: String) {
        val ic = currentInputConnection ?: return
        view?.hidePanel()
        ic.commitText(sensitiveKeyboardSpoken(ic.getTextBeforeCursor(1, 0)?.toString(), text), 1)
    }

    private companion object {
        /** How long a transform waits for Hermes; the turn itself goes on in its chat. */
        const val TRANSFORM_TIMEOUT_MS = 90_000L
    }
}
