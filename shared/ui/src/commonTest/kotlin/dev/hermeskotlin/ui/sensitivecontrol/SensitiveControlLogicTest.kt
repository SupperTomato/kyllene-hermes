package dev.hermeskotlin.ui.sensitivecontrol

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.DictationEngine
import dev.hermeskotlin.core.settings.SensitiveTalkKeyButton
import dev.hermeskotlin.core.settings.SensitiveTalkKeyGestureKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SensitiveControlLogicTest {
    private val bits = SensitiveKeyboardInputBits

    @Test
    fun everyPowerStartsOff() {
        val own = AppSettings().sensitiveControl
        assertFalse(own.keyboard)
        assertFalse(own.talkKey)
        assertFalse(own.termux)
        assertFalse(own.keyboardTransformsAgreed)
    }

    // The keyboard's field privacy.

    @Test
    fun everyPasswordKindIsAPasswordAndGetsNothing() {
        val passwords = listOf(
            bits.TYPE_CLASS_TEXT or bits.TYPE_TEXT_VARIATION_PASSWORD,
            bits.TYPE_CLASS_TEXT or bits.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            bits.TYPE_CLASS_TEXT or bits.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            bits.TYPE_CLASS_NUMBER or bits.TYPE_NUMBER_VARIATION_PASSWORD,
        )
        for (type in passwords) {
            assertEquals(SensitiveFieldKind.Password, sensitiveFieldKind(type, 0), "type $type")
            // Even where the app also asked for no learning.
            assertEquals(SensitiveFieldKind.Password, sensitiveFieldKind(type, bits.IME_FLAG_NO_PERSONALIZED_LEARNING))
            val allows = sensitiveKeyboardAllows(sensitiveFieldKind(type, 0), phoneRecognizer = true)
            assertEquals(SensitiveKeyboardDictation.Off, allows.dictation)
            assertFalse(allows.transforms)
        }
    }

    @Test
    fun aNoLearningFieldGetsOnlyThePhonesRecognizerAndNoTransform() {
        val kind = sensitiveFieldKind(bits.TYPE_CLASS_TEXT, bits.IME_FLAG_NO_PERSONALIZED_LEARNING or 0x6)
        assertEquals(SensitiveFieldKind.NoLearning, kind)
        assertEquals(SensitiveKeyboardAllows(SensitiveKeyboardDictation.PhoneOnly, transforms = false), sensitiveKeyboardAllows(kind, phoneRecognizer = true))
        assertEquals(SensitiveKeyboardAllows(SensitiveKeyboardDictation.Off, transforms = false), sensitiveKeyboardAllows(kind, phoneRecognizer = false))
        // Its audio never goes to the gateway, whatever Settings › Voice picked.
        assertFalse(sensitiveKeyboardAudioGoesToGateway(SensitiveKeyboardDictation.PhoneOnly, DictationEngine.Gateway))
    }

    @Test
    fun addressFieldsDictateButNeverSendTheirText() {
        for (type in listOf(
            bits.TYPE_CLASS_PHONE,
            bits.TYPE_CLASS_TEXT or bits.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            bits.TYPE_CLASS_TEXT or bits.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
        )) {
            val kind = sensitiveFieldKind(type, 0)
            assertEquals(SensitiveFieldKind.Address, kind)
            assertEquals(SensitiveKeyboardAllows(SensitiveKeyboardDictation.AsSettings, transforms = false), sensitiveKeyboardAllows(kind, phoneRecognizer = true))
        }
    }

    @Test
    fun anOrdinaryFieldGetsEverythingAndItsAudioGoesWhereSettingsSays() {
        // Multi-line text with auto-correct flags: still ordinary.
        val kind = sensitiveFieldKind(bits.TYPE_CLASS_TEXT or 0x20000 or 0x8000, 0x6)
        assertEquals(SensitiveFieldKind.Open, kind)
        val allows = sensitiveKeyboardAllows(kind, phoneRecognizer = false)
        assertEquals(SensitiveKeyboardDictation.AsSettings, allows.dictation)
        assertTrue(allows.transforms)
        assertTrue(sensitiveKeyboardAudioGoesToGateway(allows.dictation, DictationEngine.Gateway))
        assertFalse(sensitiveKeyboardAudioGoesToGateway(allows.dictation, DictationEngine.Device))
    }

    @Test
    fun spokenWordsAreSpacedFromWhatIsBeforeThem() {
        assertEquals("hello there", sensitiveKeyboardSpoken(null, " hello there "))
        assertEquals("hello", sensitiveKeyboardSpoken("", "hello"))
        assertEquals(" hello", sensitiveKeyboardSpoken("a", "hello"))
        assertEquals("hello", sensitiveKeyboardSpoken(" ", "hello"))
        assertEquals("hello", sensitiveKeyboardSpoken("\n", "hello"))
        assertEquals(", and so", sensitiveKeyboardSpoken("yes", ", and so"))
        assertEquals("", sensitiveKeyboardSpoken("a", "   "))
    }

    // The transforms.

    @Test
    fun aTransformSendsTheTextWithItsInstructionAndAsksForOnlyTheResult() {
        val prompt = assertNotNull(sensitiveTransformPrompt(SensitiveTransform.FixGrammar, "i has a apple"))
        assertTrue("i has a apple" in prompt)
        assertTrue("grammar" in prompt)
        assertTrue("only the result" in prompt)
        val translate = assertNotNull(sensitiveTransformPrompt(SensitiveTransform.Translate, "Hallo", language = "Hungarian"))
        assertTrue("into Hungarian" in translate)
        assertTrue("into English" in assertNotNull(sensitiveTransformPrompt(SensitiveTransform.Translate, "Hallo", language = "  ")))
        val spoken = assertNotNull(sensitiveTransformPrompt(SensitiveTransform.Spoken, "hi", instruction = "make it pirate speak"))
        assertTrue("make it pirate speak" in spoken)
    }

    @Test
    fun nothingGoesForAnEmptyOrTooLongFieldOrASpokenTransformWithNothingSaid() {
        assertNull(sensitiveTransformPrompt(SensitiveTransform.Rephrase, "   "))
        assertNull(sensitiveTransformPrompt(SensitiveTransform.Rephrase, "x".repeat(SENSITIVE_TRANSFORM_MAX_CHARS + 1)))
        assertNotNull(sensitiveTransformPrompt(SensitiveTransform.Rephrase, "x".repeat(SENSITIVE_TRANSFORM_MAX_CHARS)))
        assertNull(sensitiveTransformPrompt(SensitiveTransform.Spoken, "hi", instruction = " "))
        assertNull(sensitiveTransformPrompt(SensitiveTransform.Spoken, "hi"))
    }

    @Test
    fun aReplyIsTakenOutOfItsQuotesFenceAndPreamble() {
        assertEquals(listOf("I have an apple."), sensitiveTransformResults(SensitiveTransform.FixGrammar, "\"I have an apple.\""))
        assertEquals(listOf("I have an apple."), sensitiveTransformResults(SensitiveTransform.FixGrammar, "“I have an apple.”"))
        assertEquals(listOf("Fixed text"), sensitiveTransformResults(SensitiveTransform.FixGrammar, "Here is the corrected text:\nFixed text"))
        assertEquals(listOf("- a\n- b"), sensitiveTransformResults(SensitiveTransform.Bullets, "```markdown\n- a\n- b\n```"))
        // Quotes inside, not around: left alone.
        assertEquals(listOf("\"a\" and \"b\""), sensitiveTransformResults(SensitiveTransform.Rephrase, "\"a\" and \"b\""))
        assertEquals(emptyList(), sensitiveTransformResults(SensitiveTransform.Rephrase, "  \n "))
    }

    @Test
    fun repliesComeBackAsUpToThreeChoices() {
        val three = sensitiveTransformResults(SensitiveTransform.Replies, "1. Sounds good!\n2) \"See you then.\"\n3. Can we do 5?\n4. extra")
        assertEquals(listOf("Sounds good!", "See you then.", "Can we do 5?"), three)
        assertEquals(listOf("Yes", "No"), sensitiveTransformResults(SensitiveTransform.Replies, "Yes\n\nNo"))
    }

    // The talk key.

    @Test
    fun theTalkKeysCodesAreAndroidsVolumeKeys() {
        assertEquals(24, sensitiveTalkKeyCode(SensitiveTalkKeyButton.VolumeUp))
        assertEquals(25, sensitiveTalkKeyCode(SensitiveTalkKeyButton.VolumeDown))
    }

    @Test
    fun aShortPressStillChangesTheVolumeAndTalksNever() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.Hold, holdMs = 450)
        val down = key.onKey(down = true, repeat = 0, timeMs = 1_000)
        assertTrue(down.consume)
        assertEquals(1_450L, down.timerAtMs)
        val up = key.onKey(down = false, repeat = 0, timeMs = 1_200)
        assertEquals(listOf(SensitiveKeyStep.Volume), up.steps)
        // The timer it had asked for comes due late: nothing happens.
        assertEquals(emptyList(), key.onTimer(1_450).steps)
        assertFalse(key.talking)
    }

    @Test
    fun holdingTalksAndLettingGoSends() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.Hold, holdMs = 450, maxTalkMs = 60_000)
        key.onKey(down = true, repeat = 0, timeMs = 0)
        // Android's key repeats while held are taken, and don't restart anything.
        assertEquals(emptyList(), key.onKey(down = true, repeat = 3, timeMs = 300).steps)
        val held = key.onTimer(450)
        assertEquals(listOf(SensitiveKeyStep.TalkDown), held.steps)
        assertEquals(60_450L, held.timerAtMs)
        assertTrue(key.talking)
        val up = key.onKey(down = false, repeat = 0, timeMs = 5_000)
        assertEquals(listOf(SensitiveKeyStep.TalkUp), up.steps)
        assertTrue(up.consume)
        assertFalse(key.talking)
    }

    @Test
    fun talkingStopsByItselfWhenTheReleaseNeverComes() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.Hold, holdMs = 450, maxTalkMs = 10_000)
        key.onKey(down = true, repeat = 0, timeMs = 0)
        key.onTimer(450)
        assertEquals(listOf(SensitiveKeyStep.TalkUp), key.onTimer(10_450).steps)
        // The late release is taken quietly.
        val late = key.onKey(down = false, repeat = 0, timeMs = 20_000)
        assertTrue(late.consume)
        assertEquals(emptyList(), late.steps)
    }

    @Test
    fun pressingTwiceTalksAndOnceMoreSends() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.DoublePress, gapMs = 350)
        key.onKey(down = true, repeat = 0, timeMs = 0)
        assertEquals(350L + 100, key.onKey(down = false, repeat = 0, timeMs = 100).timerAtMs)
        assertEquals(listOf(SensitiveKeyStep.TalkDown), key.onKey(down = true, repeat = 0, timeMs = 250).steps)
        assertEquals(emptyList(), key.onKey(down = false, repeat = 0, timeMs = 320).steps)
        assertTrue(key.talking)
        // The first press's old timer doesn't end it.
        assertEquals(emptyList(), key.onTimer(450).steps)
        assertTrue(key.talking)
        assertEquals(listOf(SensitiveKeyStep.TalkUp), key.onKey(down = true, repeat = 0, timeMs = 4_000).steps)
        assertEquals(emptyList(), key.onKey(down = false, repeat = 0, timeMs = 4_100).steps)
        assertFalse(key.talking)
    }

    @Test
    fun oneLonePressInDoublePressModeIsAVolumeStep() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.DoublePress, gapMs = 350)
        key.onKey(down = true, repeat = 0, timeMs = 0)
        key.onKey(down = false, repeat = 0, timeMs = 80)
        assertEquals(listOf(SensitiveKeyStep.Volume), key.onTimer(430).steps)
        assertFalse(key.talking)
    }

    @Test
    fun aResetWhileTalkingSendsAndOtherwiseDoesNothing() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.Hold, holdMs = 100)
        assertEquals(emptyList(), key.reset())
        key.onKey(down = true, repeat = 0, timeMs = 0)
        key.onTimer(100)
        assertEquals(listOf(SensitiveKeyStep.TalkUp), key.reset())
        assertFalse(key.talking)
    }

    // Termux.

    @Test
    fun onlyShellAndPythonBlocksRunInTermux() {
        assertEquals(SensitiveTermuxShell.Bash, sensitiveTermuxShell(null))
        assertEquals(SensitiveTermuxShell.Bash, sensitiveTermuxShell("Bash"))
        assertEquals(SensitiveTermuxShell.Bash, sensitiveTermuxShell("sh"))
        assertEquals(SensitiveTermuxShell.Python, sensitiveTermuxShell("python3"))
        assertNull(sensitiveTermuxShell("kotlin"))
        assertNull(sensitiveTermuxShell("json"))
        assertNull(sensitiveTermuxCommand("{}", "json"))
        assertNull(sensitiveTermuxCommand("  \n", "bash"))
    }

    @Test
    fun aBlockRunsExactlyAsWrittenWithBashOrPython() {
        val bash = assertNotNull(sensitiveTermuxCommand("ls -la ~\necho 'done'\n", "bash"))
        assertEquals("/data/data/com.termux/files/usr/bin/bash", bash.path)
        assertEquals(listOf("-c", "ls -la ~\necho 'done'"), bash.arguments)
        assertEquals("ls -la ~\necho 'done'", bash.code)
        val python = assertNotNull(sensitiveTermuxCommand("print(1)", "py"))
        assertEquals("/data/data/com.termux/files/usr/bin/python3", python.path)
        assertEquals(listOf("-c", "print(1)"), python.arguments)
    }

    @Test
    fun aConsoleTranscriptRunsOnlyItsPromptedLines() {
        val run = assertNotNull(sensitiveTermuxCommand("$ uname -a\nLinux localhost 5.10\n$ whoami\nu0_a123", "console"))
        assertEquals("uname -a\nwhoami", run.code)
        // A console block without prompts is its commands as they stand.
        assertEquals("pwd", assertNotNull(sensitiveTermuxCommand("pwd", "console")).code)
    }

    @Test
    fun termuxsContractIsThePublishedOne() {
        assertEquals("com.termux.RUN_COMMAND", SensitiveTermuxContract.ACTION)
        assertEquals("com.termux.app.RunCommandService", SensitiveTermuxContract.SERVICE)
        assertEquals("com.termux.permission.RUN_COMMAND", SensitiveTermuxContract.PERMISSION)
        assertEquals("com.termux.RUN_COMMAND_PATH", SensitiveTermuxContract.EXTRA_COMMAND_PATH)
        assertEquals("com.termux.RUN_COMMAND_ARGUMENTS", SensitiveTermuxContract.EXTRA_ARGUMENTS)
        assertEquals("com.termux.RUN_COMMAND_SESSION_ACTION", SensitiveTermuxContract.EXTRA_SESSION_ACTION)
        assertEquals("0", SensitiveTermuxContract.SESSION_ACTION_SWITCH_AND_OPEN)
    }
}
