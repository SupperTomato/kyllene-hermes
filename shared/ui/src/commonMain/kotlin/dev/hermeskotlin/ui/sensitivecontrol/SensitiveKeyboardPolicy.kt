package dev.hermeskotlin.ui.sensitivecontrol

import dev.hermeskotlin.core.settings.DictationEngine

/*
 * The Hermes keyboard (R3-20-1, after aide-hermes' SensitiveFieldPolicy; reimplemented, the fork has no licence): what
 * the keyboard may do in the field it types into. Pure, so both the keyboard and its tests read the same rules.
 */

/** Android's `InputType` and `EditorInfo` bits the keyboard reads; the values are Android's (checked by a phone test). */
object SensitiveKeyboardInputBits {
    const val TYPE_MASK_CLASS = 0x0000000f
    const val TYPE_MASK_VARIATION = 0x00000ff0
    const val TYPE_CLASS_TEXT = 0x00000001
    const val TYPE_CLASS_NUMBER = 0x00000002
    const val TYPE_CLASS_PHONE = 0x00000003
    const val TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x00000020
    const val TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
    const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    const val TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0x000000d0
    const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000e0
    const val TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010
    const val IME_FLAG_NO_PERSONALIZED_LEARNING = 0x1000000
}

/** What kind of field the keyboard types into, as far as privacy goes. */
enum class SensitiveFieldKind {
    /** An ordinary field: everything the keyboard does. */
    Open,

    /** A password or PIN (text, visible, web or number password): Hermes does nothing here. */
    Password,

    /** The app asked keyboards not to learn from it (incognito tabs, private chats): nothing leaves the phone. */
    NoLearning,

    /** An email address or phone number: dictation as usual, but its text is never sent. */
    Address,
}

/** Classifies a field from its `inputType` and `imeOptions`. A password beats everything else. */
fun sensitiveFieldKind(inputType: Int, imeOptions: Int): SensitiveFieldKind {
    val bits = SensitiveKeyboardInputBits
    val cls = inputType and bits.TYPE_MASK_CLASS
    val variation = inputType and bits.TYPE_MASK_VARIATION
    val password = when (cls) {
        bits.TYPE_CLASS_TEXT -> variation == bits.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == bits.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == bits.TYPE_TEXT_VARIATION_WEB_PASSWORD
        bits.TYPE_CLASS_NUMBER -> variation == bits.TYPE_NUMBER_VARIATION_PASSWORD
        else -> false
    }
    if (password) return SensitiveFieldKind.Password
    if (imeOptions and bits.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return SensitiveFieldKind.NoLearning
    if (cls == bits.TYPE_CLASS_PHONE) return SensitiveFieldKind.Address
    if (cls == bits.TYPE_CLASS_TEXT &&
        (variation == bits.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || variation == bits.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
    ) {
        return SensitiveFieldKind.Address
    }
    return SensitiveFieldKind.Open
}

/** Where the keyboard's dictation may write words down in a field. */
enum class SensitiveKeyboardDictation {
    /** No dictation here. */
    Off,

    /** Only the phone's own recognizer, never the gateway: nothing said leaves the phone. */
    PhoneOnly,

    /** As Settings › Voice picks: the phone's recognizer or the gateway's speech-to-text. */
    AsSettings,
}

/** What the keyboard offers in a field: dictation, and the transforms that send the field's text to Hermes. */
data class SensitiveKeyboardAllows(val dictation: SensitiveKeyboardDictation, val transforms: Boolean)

/**
 * What the keyboard may do in a field of [kind]: in a password field nothing at all; where the app asked for no
 * learning, only the phone's own recognizer ([phoneRecognizer]: one is there) and no transform; in an address field,
 * dictation as usual and no transform.
 */
fun sensitiveKeyboardAllows(kind: SensitiveFieldKind, phoneRecognizer: Boolean): SensitiveKeyboardAllows = when (kind) {
    SensitiveFieldKind.Password -> SensitiveKeyboardAllows(SensitiveKeyboardDictation.Off, transforms = false)
    SensitiveFieldKind.NoLearning -> SensitiveKeyboardAllows(
        if (phoneRecognizer) SensitiveKeyboardDictation.PhoneOnly else SensitiveKeyboardDictation.Off,
        transforms = false,
    )
    SensitiveFieldKind.Address -> SensitiveKeyboardAllows(SensitiveKeyboardDictation.AsSettings, transforms = false)
    SensitiveFieldKind.Open -> SensitiveKeyboardAllows(SensitiveKeyboardDictation.AsSettings, transforms = true)
}

/** Where dictation's audio goes with [allowed] and the engine Settings › Voice picks: the gateway only when both say so. */
fun sensitiveKeyboardAudioGoesToGateway(allowed: SensitiveKeyboardDictation, engine: DictationEngine): Boolean =
    allowed == SensitiveKeyboardDictation.AsSettings && engine == DictationEngine.Gateway

/**
 * What to put in the field for [spoken] words with [before] just before the cursor: a space between them unless the
 * field is empty there, already ends in whitespace, or the words start with punctuation that hangs on the word before.
 */
fun sensitiveKeyboardSpoken(before: String?, spoken: String): String {
    val words = spoken.trim()
    if (words.isEmpty()) return ""
    val last = before?.lastOrNull() ?: return words
    if (last.isWhitespace()) return words
    if (words.first() in ".,;:!?)]}%…") return words
    return " $words"
}
