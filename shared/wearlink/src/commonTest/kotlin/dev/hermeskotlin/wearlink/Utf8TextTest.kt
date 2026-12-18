package dev.hermeskotlin.wearlink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Utf8TextTest {

    @Test
    fun sizesAreCountedInUtf8Bytes() {
        assertEquals(5, utf8Size("hello"))
        assertEquals(2, utf8Size("é"))
        assertEquals(3, utf8Size("…"))
        assertEquals(4, utf8Size("🙂"))
        assertEquals(4 + 1 + 2, utf8Size("🙂aé"))
    }

    @Test
    fun aCutNeverSplitsACharacter() {
        assertEquals("ab", takeUtf8("ab🙂", 5))
        assertEquals("ab🙂", takeUtf8("ab🙂", 6))
        assertEquals("🙂", takeUtf8("ab🙂c", 4, from = 2))
        assertEquals("", takeUtf8("é", 1))
    }

    @Test
    fun aClippedTextEndsWithDotsWithinItsBudget() {
        val clipped = clipUtf8("one two three four five six seven eight", 20)
        assertTrue(utf8Size(clipped) <= 20, clipped)
        assertTrue(clipped.endsWith("..."), clipped)
        assertEquals("short", clipUtf8("short", 20))
        val emoji = clipUtf8("🙂".repeat(10), 13)
        assertEquals("🙂🙂...", emoji)
    }
}
