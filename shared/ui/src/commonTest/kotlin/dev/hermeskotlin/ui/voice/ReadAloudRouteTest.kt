package dev.hermeskotlin.ui.voice

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadAloudRouteTest {
    @Test
    fun sentencesTheGatewaysVoiceCantSpeakGoToThePhone() {
        // An English-only gateway voice, on a phone set to Chinese.
        val route = readAloudRouteFor(listOf("zh")) { it == null || it == "en" }
        val pieces = route.pieces("The build passed. 测试都通过了。还有别的吗？ Anything else?")
        // speechChunks joins a piece's sentences with a space, which a voice doesn't say.
        assertEquals(
            listOf("The build passed." to false, "测试都通过了。还有别的吗？" to true, "Anything else?" to false),
            pieces.map { (text, phone) -> text.replace("。 ", "。") to phone },
        )
    }

    @Test
    fun aVoiceThatSpeaksEverythingKeepsTheReplyWhole() {
        val route = readAloudRouteFor(listOf("zh")) { true }
        assertEquals(listOf("Hello there. 你好。" to false), route.pieces("Hello there. 你好。"))
    }
}
