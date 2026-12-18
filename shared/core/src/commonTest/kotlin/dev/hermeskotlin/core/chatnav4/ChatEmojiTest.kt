package dev.hermeskotlin.core.chatnav4

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatEmojiTest {
    @Test
    fun greetingsSlashCommandsAndEmptyPromptsDontCount() {
        assertFalse(chatEmojiQualifies(""))
        assertFalse(chatEmojiQualifies("   "))
        assertFalse(chatEmojiQualifies("/model gpt-5"))
        assertFalse(chatEmojiQualifies("hi!"))
        assertFalse(chatEmojiQualifies("Good morning Hermes"))
        assertFalse(chatEmojiQualifies("thanks, ok"))
        assertTrue(chatEmojiQualifies("Plan two easy days in Kyoto"))
        assertTrue(chatEmojiQualifies("hi, can you check the backups?"))
    }

    @Test
    fun takesTheFirstEmojiOfTheReplyWithWhatJoinsIt() {
        assertEquals("\uD83C\uDFEF", chatEmojiFrom("\uD83C\uDFEF"))
        assertEquals("\uD83D\uDDFE", chatEmojiFrom("Sure: \uD83D\uDDFE is a good one \uD83C\uDFEF"))
        // A variation selector stays on.
        assertEquals("\u2708\uFE0F", chatEmojiFrom("\u2708\uFE0F"))
        // A skin tone and a joined sequence.
        assertEquals("\uD83D\uDC4B\uD83C\uDFFD", chatEmojiFrom("\uD83D\uDC4B\uD83C\uDFFD hi"))
        assertEquals("\uD83D\uDC69\u200D\uD83D\uDCBB", chatEmojiFrom("\uD83D\uDC69\u200D\uD83D\uDCBB"))
        // A flag is two regional letters.
        assertEquals("\uD83C\uDDEF\uD83C\uDDF5", chatEmojiFrom("\uD83C\uDDEF\uD83C\uDDF5"))
        assertNull(chatEmojiFrom("Kyoto"))
        assertNull(chatEmojiFrom(""))
    }

    @Test
    fun eachChatIsClaimedOnceEvenWhenItsAskFailed() = runTest {
        val kv = InMemoryKeyValueStore()
        val store = ChatEmojiStore(kv)
        assertTrue(store.claim("c1"))
        assertFalse(store.claim("c1"))
        // Read again from the device: still claimed.
        assertFalse(ChatEmojiStore(kv).claim("c1"))
        store.set("c2", "\uD83C\uDFEF")
        assertFalse(store.claim("c2"))
        assertEquals(mapOf("c2" to "\uD83C\uDFEF"), ChatEmojiStore(kv).also { it.load() }.emoji.value)
        store.forget(listOf("c2"))
        assertTrue(store.emoji.value.isEmpty())
    }
}
