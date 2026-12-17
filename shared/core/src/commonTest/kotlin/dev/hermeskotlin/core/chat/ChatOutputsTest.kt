package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.SessionsApi
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class ChatOutputsTest {

    private fun sent(vararg attachments: ShownAttachment) = ChatMessage.User("u${attachments.size}", "see attached", attachments = attachments.toList())

    private fun reply(text: String, tools: List<ToolActivity> = emptyList()) = ChatMessage.Assistant("a", text = text, tools = tools)

    @Test
    fun sentFilesAreFoundInTheChatsFolderAndImagesWhereTheGatewayKeepsThem() {
        val messages = listOf(
            sent(
                ShownAttachment("1", "photo.jpg", AttachmentKind.Image, gatewayPath = "/home/x/images/photo.jpg"),
                ShownAttachment("2", "CV.pdf", AttachmentKind.Pdf, refPath = "attachments/CV.pdf"),
            ),
        )
        assertEquals(
            listOf(
                SessionDocument("photo.jpg", DocumentOrigin.Sent, isImage = true, file = GatewayFile("/home/x/images/photo.jpg")),
                SessionDocument("CV.pdf", DocumentOrigin.Sent, isImage = false, file = GatewayFile("/work/attachments/CV.pdf")),
            ),
            documentsOf(messages, cwd = "/work/"),
        )
    }

    @Test
    fun aRelativeFileWithoutAKnownFolderIsListedButHasNothingToOpen() {
        val docs = documentsOf(listOf(sent(ShownAttachment("1", "CV.pdf", AttachmentKind.Pdf, refPath = "attachments/CV.pdf"))))
        assertEquals(listOf("CV.pdf"), docs.map { it.name })
        assertNull(docs.single().file)
    }

    @Test
    fun deliveredFilesAndGeneratedPicturesAreProducedButWebPicturesAreNot() {
        val generated = GeneratedImage("/cache/gen.png", listOf("/cache/gen.png"))
        val messages = listOf(
            reply(
                "Done: MEDIA:/out/report.xlsx and ![chart](https://example.com/c.png) and ![local](/out/chart.png)",
                tools = listOf(ToolActivity("t", "image_generate", generatedImage = generated)),
            ),
        )
        assertEquals(
            listOf("gen.png", "chart.png", "report.xlsx"),
            documentsOf(messages).map { it.name },
        )
        assertEquals(setOf(DocumentOrigin.Produced), documentsOf(messages).map { it.origin }.toSet())
        assertEquals(GatewayFile("/out/report.xlsx"), documentsOf(messages).last().file)
    }

    @Test
    fun theSameFileTwiceIsListedOnce() {
        val messages = listOf(reply("MEDIA:/out/report.xlsx"), reply("Again: MEDIA:/out/report.xlsx"))
        assertEquals(1, documentsOf(messages).size)
    }

    @Test
    fun attachmentReferenceLinesKeepTheirPath() {
        val (shown, text) = splitAttachmentRefs("@file:attachments/CV.pdf\n@file:notes.txt\nSummarise", "k")
        assertEquals("Summarise", text)
        assertEquals(listOf("attachments/CV.pdf", "notes.txt"), shown.map { it.refPath })
        assertNull(shown[0].gatewayPath)
    }

    @Test
    fun linksAreTheRepliesWebAddressesOnceEach() {
        val messages = listOf(
            ChatMessage.User("u", "look at https://ignored.example/user"),
            reply("See [the docs](https://docs.example.com/guide) and https://example.org/a, then https://docs.example.com/guide."),
        )
        assertEquals(listOf("https://docs.example.com/guide", "https://example.org/a"), linksOf(messages))
    }

    @Test
    fun theLibraryCollectsWhatTheAgentProducedAcrossRecentChats() = runTest {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val sessions = SessionsApi(createHttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/sessions" -> respond(
                    """{"sessions":[{"id":"a","title":"Report","last_active":200.0},{"id":"b","title":"Broken","last_active":100.0}]}""",
                    HttpStatusCode.OK, json,
                )
                "/api/sessions/a/messages" -> respond(
                    """{"session_id":"a","messages":[
                      {"role":"user","content":"make the report"},
                      {"role":"assistant","content":"Here: MEDIA:/out/report.md and https://example.com/source"}
                    ]}""",
                    HttpStatusCode.OK, json,
                )
                else -> respond("""{"detail":"boom"}""", HttpStatusCode.InternalServerError, json)
            }
        }))
        val contents = assertIs<ApiResult.Success<LibraryContents>>(
            ChatOutputsLibrary(sessions).collect(GatewayUrl.parse("https://hermes.example.ts.net"), null),
        ).value
        assertEquals(1, contents.chatsRead)
        assertEquals(1, contents.chatsSkipped)
        assertEquals(listOf("/out/report.md"), contents.items.mapNotNull { it.document?.file?.path })
        assertEquals(listOf("https://example.com/source"), contents.items.mapNotNull { it.link })
        assertEquals(setOf("Report"), contents.items.map { it.chatTitle }.toSet())
    }

    @Test
    fun aChatWithoutATitleIsNamedByItsPreview() {
        val items = ChatOutputsLibrary.libraryItemsOf(SessionSummary("x", title = " ", preview = "first words"), listOf(reply("MEDIA:/o/a.png")))
        assertEquals("first words", items.single().chatTitle)
    }
}
