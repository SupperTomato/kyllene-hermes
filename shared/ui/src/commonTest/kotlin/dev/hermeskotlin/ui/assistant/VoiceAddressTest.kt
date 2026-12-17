package dev.hermeskotlin.ui.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceAddressTest {
    private val bots = listOf(
        VoiceAddressee("codex", "Codex"),
        VoiceAddressee("scribe-2", "Scribe"),
        VoiceAddressee("chef", "小厨"),
    )

    @Test
    fun askingABotByNameGoesToThatBot() {
        assertEquals(VoiceAddress.Bot("codex", "whether the build passed"), parseVoiceAddress("Ask Codex whether the build passed", bots))
        assertEquals(VoiceAddress.Bot("codex", "fix the tests"), parseVoiceAddress("hey, tell codex to fix the tests", bots))
        assertEquals(VoiceAddress.Bot("scribe-2", "note this down"), parseVoiceAddress("Tell Scribe: note this down", bots))
        // A recognizer's split name, and the profile name with its dash said as a space.
        assertEquals(VoiceAddress.Bot("codex", "what's left"), parseVoiceAddress("ask Code x, what's left", bots))
        assertEquals(VoiceAddress.Bot("scribe-2", "hello"), parseVoiceAddress("ask scribe 2 hello", bots))
    }

    @Test
    fun chineseAddressingToo() {
        assertEquals(VoiceAddress.Bot("codex", "构建过了吗"), parseVoiceAddress("问Codex构建过了吗", bots))
        assertEquals(VoiceAddress.Bot("chef", "今晚吃什么"), parseVoiceAddress("问问小厨，今晚吃什么", bots))
        assertEquals(VoiceAddress.Chat("旅行"), parseVoiceAddress("打开旅行对话", bots))
    }

    @Test
    fun anOrdinaryQuestionIsLeftAsItIs() {
        assertNull(parseVoiceAddress("Ask me anything about Rome", bots))
        assertNull(parseVoiceAddress("What's the weather tomorrow", bots))
        assertNull(parseVoiceAddress("tell Codexes apart", bots))
        assertNull(parseVoiceAddress("让我想想", bots))
        assertFalse(looksAddressed("What's the weather"))
        assertTrue(looksAddressed("Ask Codex"))
    }

    @Test
    fun switchingToAChatOrABot() {
        assertEquals(VoiceAddress.Chat("groceries"), parseVoiceAddress("Switch to my groceries chat", bots))
        assertEquals(VoiceAddress.Chat("trip planning"), parseVoiceAddress("open the trip planning conversation.", bots))
        assertEquals(VoiceAddress.Bot("codex", ""), parseVoiceAddress("switch to Codex", bots))
        assertNull(parseVoiceAddress("open", bots))
    }

    @Test
    fun aChatIsOnlyOpenedWhenItsTitleIsTheOneNamed() {
        assertTrue(chatTitleNamed("Groceries for the week", "groceries"))
        assertTrue(chatTitleNamed("旅行计划", "旅行"))
        assertFalse(chatTitleNamed("Weekend plans", "pod bay doors"))
        assertFalse(chatTitleNamed("", "x"))
    }
}
