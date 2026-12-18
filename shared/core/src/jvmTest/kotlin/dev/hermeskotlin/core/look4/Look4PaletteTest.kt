package dev.hermeskotlin.core.look4

import dev.hermeskotlin.core.appearance3.*
import dev.hermeskotlin.core.settings.*
import kotlin.test.*
import kotlinx.serialization.json.*

class Look4PaletteTest {
    private val spec = assertNotNull(look4ParseThemeFence("palette", """
        name: Tidepool
        light:
          background: '#FFE8D3'
          accent: '#AF4A56'
        dark:
          background: '#212438'
          accent: '#E4896B'
        layout: ignore
    """.trimIndent()))

    @Test fun parsesColorsAndKeepsTextReadable() {
        assertEquals(0xFFE8D3, spec.side(dark = false).background)
        assertEquals(0x212438, spec.side(dark = true).background)
        for (dark in listOf(false, true)) {
            val palette = appearance3ParsePalette(look4StoredPalette(spec, dark))
            assertTrue(appearance3WorstTextContrast(palette) >= 4.5)
        }
        assertNull(look4ParseThemeFence("palette", "{\"accent\":\"#123\"}"))
        assertNull(look4ParseThemeFence("json", "background: #123\naccent: #456"))
    }

    @Test fun applyAndUndoChangeOnlyColors() {
        val original = AppSettings(appearance3 = Appearance3Settings(typeface = "system", highContrast = "amber"))
        val applied = original.withLook4Theme(spec)
        assertTrue(applied.showsLook4Theme(spec))
        assertEquals(applied, applied.withLook4Theme(spec))
        assertEquals(original, applied.undoLook4Theme())
        assertEquals("other", applied.copy(appearance3 = applied.appearance3.copy(typeface = "other")).undoLook4Theme()?.appearance3?.typeface)
        val paper = original.copy(eInk4 = EInk4Settings(enabled = true))
        assertEquals(paper, paper.withLook4Theme(spec))
    }

    @Test fun gatewayToolProposesAFenceAndDeclinesLayout() {
        val accentOnly = buildJsonObject { put("accent", "#5C78CC") }
        val answer = assertNotNull(look4ThemeToolReply(accentOnly))
        val payload = Json.parseToJsonElement(answer.getValue("value").jsonPrimitive.content).jsonObject
        assertFalse(payload.getValue("success").jsonPrimitive.boolean)
        val fence = payload.getValue("reply_fence").jsonPrimitive.content
        val parsed = assertNotNull(look4ParseThemeFence("luna-theme", fence.substringAfter('\n').substringBeforeLast('\n')))
        assertEquals(0x5C78CC, parsed.side(false).accent)
        assertNull(look4ThemeToolReply(buildJsonObject { put("layout", "focus") }))
    }
}
