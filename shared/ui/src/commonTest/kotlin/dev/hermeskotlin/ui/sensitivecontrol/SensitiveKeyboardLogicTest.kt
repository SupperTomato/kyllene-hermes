package dev.hermeskotlin.ui.sensitivecontrol

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.DictationEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SensitiveKeyboardLogicTest {
    private val bits = SensitiveKeyboardInputBits

    @Test
    fun everyPowerStartsOff() {
        val own = AppSettings().sensitiveControl
        assertFalse(own.keyboard)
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
}
