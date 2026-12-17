package dev.hermeskotlin.ui.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class FilesCanvasBlocksTest {

    @Test
    fun codeBlocksAndTablesAreFoundThenTheWholeReply() {
        val reply = """
            Here:

            ```kotlin
            val x = 1
            ```

            | Name | Age |
            | --- | ---: |
            | Ann | 3 |
            | Bo \| Jo | 4 |

            Done.
        """.trimIndent()
        val blocks = filesCanvasBlocks(reply)
        assertEquals(3, blocks.size)
        assertEquals(FilesCanvasBlock.Code("kotlin", "val x = 1"), blocks[0])
        assertEquals(FilesCanvasBlock.Table(listOf(listOf("Name", "Age"), listOf("Ann", "3"), listOf("Bo | Jo", "4"))), blocks[1])
        assertIs<FilesCanvasBlock.Document>(blocks[2])
    }

    @Test
    fun aLongerFenceIsClosedOnlyByOneAsLong() {
        val reply = "````md\n```\ninner\n```\n````"
        assertEquals(FilesCanvasBlock.Code("md", "```\ninner\n```"), filesCanvasBlocks(reply).first())
    }

    @Test
    fun aPlainReplyIsOnlyADocument() {
        assertEquals(listOf<FilesCanvasBlock>(FilesCanvasBlock.Document("Just words.")), filesCanvasBlocks("Just words."))
    }

    @Test
    fun editedPartsGoBackAsMarkdown() {
        assertEquals("| A | B |\n| --- | --- |\n| 1 \\| 2 |  |", filesTableMarkdown(listOf(listOf("A", "B"), listOf("1 | 2"))))
        assertEquals("```py\nprint(1)\n```", filesCodeMarkdown("py", "print(1)\n"))
        assertEquals("~~~~\na ``` b\n~~~~", filesCodeMarkdown("", "a ``` b"))
    }
}
