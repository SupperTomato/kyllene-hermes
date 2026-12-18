package dev.hermeskotlin.core.desktop4

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The vault's link graph: wikilinks, resolving them, backlinks, renaming, completion and the layout. */
class Vault4IndexTest {
    private fun note(relative: String, text: String) = Vault4Note("/vault/$relative", relative, text)

    private val vault = listOf(
        note("Home.md", "Start at [[Projects/Garden|the garden]] and [[Reading]].\n![[diagram.png]] [[Nowhere]]"),
        note("Projects/Garden.md", "Back to [[Home#Top]]. See `[[not a link]]`.\n```\n[[Also not]]\n```\n[[Reading]]"),
        note("Reading.md", "Nothing links out."),
        note("Archive/Reading.md", "An older [[Reading]] list, [[Home]]."),
    )

    @Test
    fun linksAreReadOutsideCode() {
        val links = vault4Links(vault[1].text)
        assertEquals(listOf("Home", "Reading"), links.map { it.target })
        assertEquals("Top", links[0].heading)
        val home = vault4Links(vault[0].text)
        assertEquals(Vault4Link("Projects/Garden", alias = "the garden"), home[0])
        assertTrue(home.any { it.target == "diagram.png" && it.embed })
    }

    @Test
    fun theIndexResolvesNamesAndPathsAndListsBacklinks() {
        val index = Vault4Index(vault)
        val home = 0
        val garden = 1
        val reading = 2
        val archived = 3
        assertEquals(garden, index.resolve("Projects/Garden"))
        assertEquals(garden, index.resolve("garden"))
        // Two notes called Reading: the one in the same folder wins.
        assertEquals(archived, index.resolve("Reading", from = archived))
        assertEquals(reading, index.resolve("Reading", from = home))
        assertNull(index.resolve("Nowhere"))
        // By name: Garden, then the archived Reading (whose own link to Reading resolves to itself and is dropped).
        assertEquals(listOf(garden, archived), index.backlinks(home))
        assertTrue(archived to archived !in index.edges)
        assertTrue(home to garden in index.edges)
        assertTrue(home to reading in index.edges)
        assertEquals(listOf("diagram.png", "Nowhere"), index.unresolved[home])
        assertEquals(listOf("", "Archive", "Projects"), index.regions)
        assertEquals("Projects", vault[1].region)
        assertEquals("", vault[0].region)
    }

    @Test
    fun completionPutsNamesThatStartWithTheTextFirst() {
        val index = Vault4Index(vault + note("Garden tools.md", "") + note("My garden diary.md", ""))
        assertEquals(listOf("Garden", "Garden tools", "My garden diary"), index.complete("gar").map { it.name })
        assertEquals("rea", vault4OpenLink("See [[rea"))
        assertNull(vault4OpenLink("See [[Reading]] then"))
        assertNull(vault4OpenLink("no link here"))
        assertEquals("", vault4OpenLink("a [["))
    }

    @Test
    fun renamingRewritesLinksButNotCode() {
        val text = "[[Garden]], [[Projects/Garden#Beds|beds]], [[garden]] and [[Gardening]]\n`[[Garden]]`\n```\n[[Garden]]\n```"
        val renamed = vault4RenameLinks(text, "Garden", "Allotment")
        assertEquals(
            "[[Allotment]], [[Projects/Allotment#Beds|beds]], [[Allotment]] and [[Gardening]]\n`[[Garden]]`\n```\n[[Garden]]\n```",
            renamed,
        )
        assertEquals(text, vault4RenameLinks(text, "Garden", "Garden"))
    }

    @Test
    fun theLayoutIsStableAndInsideTheSquare() {
        val index = Vault4Index(vault)
        val a = vault4Layout(index)
        val b = vault4Layout(index)
        assertEquals(a, b)
        assertEquals(vault.size, a.size)
        assertTrue(a.all { (x, y) -> x in 0f..1f && y in 0f..1f })
        assertEquals(emptyList(), vault4Layout(Vault4Index(emptyList())))
        assertEquals(listOf(0.5f to 0.5f), vault4Layout(Vault4Index(listOf(vault[0]))))
    }

    @Test
    fun aBigVaultIsLaidOutQuickly() {
        val many = (0 until 600).map { i -> note("F${i % 5}/N$i.md", "[[N${(i * 7) % 600}]] [[N${(i + 1) % 600}]]") }
        val index = Vault4Index(many)
        val positions = vault4Layout(index, iterations = 40)
        assertEquals(600, positions.size)
        assertTrue(index.edges.size > 600)
    }
}
