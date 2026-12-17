package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertTrue

/** The platform's conversion: real where ICU is there, nothing (never a crash) where it isn't. */
class ChineseScriptIcuTest {

    @Test
    fun convertsWhereIcuIsAndOtherwiseLeavesTheWords() {
        val simplified = platformChineseConvert("說話", toTraditional = false)
        assertTrue(simplified == null || simplified == "说话", "got $simplified")
        val traditional = platformChineseConvert("说话", toTraditional = true)
        assertTrue(traditional == null || traditional == "說話", "got $traditional")
    }
}
