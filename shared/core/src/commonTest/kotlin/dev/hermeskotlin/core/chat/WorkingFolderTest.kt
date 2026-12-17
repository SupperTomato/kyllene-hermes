package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WorkingFolderTest {

    private fun info(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun theChatsFolderComesFromSessionInfoAndABlankOneKeepsTheLast() {
        val start = ChatState()
        assertNull(start.workingFolder)
        val moved = start.withInfo(info("""{"cwd":"/srv/app","branch":"main"}"""))
        assertEquals("/srv/app", moved.workingFolder)
        // A partial info (a model switch) says nothing about the folder.
        assertEquals("/srv/app", moved.withInfo(info("""{"model":"m"}""")).workingFolder)
        assertEquals("/srv/app", moved.withInfo(info("""{"cwd":" "}""")).workingFolder)
    }
}
