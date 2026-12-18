package dev.hermeskotlin.core.desktop4

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The preview's wikilinks as links that follow notes inside the vault. */
class Vault4PreviewTest {
    @Test
    fun wikilinksBecomeVaultLinksOutsideCode() {
        val text = "See [[Garden plan|the garden]], [[Home#Top]] and ![[map.png]].\n`[[code]]`\n```\n[[fenced]]\n```"
        assertEquals(
            "See [the garden](luna-vault:Garden%20plan), [Home#Top](luna-vault:Home) and [map.png](luna-vault:map.png).\n`[[code]]`\n```\n[[fenced]]\n```",
            vault4PreviewMarkdown(text, ::vault4LinkHref),
        )
    }

    @Test
    fun linkAddressesRoundTrip() {
        for (name in listOf("Garden plan", "Projects/Seeds", "Café (2026) & co", "日记")) {
            assertEquals(name, vault4LinkTarget(vault4LinkHref(name)))
        }
        assertNull(vault4LinkTarget("https://fixture.example"))
    }

    @Test
    fun linksBothWaysCountAsOnePair() {
        val notes = listOf(
            Vault4Note("/v/A.md", "A.md", "[[B]] [[C]]"),
            Vault4Note("/v/B.md", "B.md", "[[A]]"),
            Vault4Note("/v/C.md", "C.md", ""),
        )
        val index = Vault4Index(notes)
        assertEquals(3, index.edges.size)
        assertEquals(2, index.linkedPairs)
    }
}
