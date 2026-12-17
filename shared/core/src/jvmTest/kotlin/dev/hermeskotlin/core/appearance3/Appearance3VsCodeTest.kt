package dev.hermeskotlin.core.appearance3

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Appearance3VsCodeTest {

    private val themeJsonc = """
        // A theme as VS Code writes it
        {
          "name": "Night Owl-ish", /* block */
          "type": "dark",
          "colors": {
            "editor.background": "#011627",
            "editor.foreground": "#d6deeb",
            "button.background": "#7e57c2cc",
            "editorError.foreground": "#EF5350", // trailing comma next
          },
          "tokenColors": [ { "scope": "comment", "settings": { "foreground": "#637777" } }, ],
        }
    """.trimIndent()

    @Test
    fun aJsoncThemeParsesAndConvertsToReadableColours() {
        val theme = assertNotNull(appearance3ParseVsCodeTheme(themeJsonc))
        assertEquals("Night Owl-ish", theme.name)
        assertEquals(true, theme.dark)
        assertTrue(appearance3VsCodeIsDark(theme))
        val colors = appearance3VsCodeColors(theme)
        assertEquals(0x011627, colors.background)
        assertEquals(0xD6DEEB, colors.foreground)
        assertEquals(0xEF5350, colors.destructive)
        val palette = appearance3ParsePalette(appearance3VsCodePalette(theme))
        assertEquals(0x011627, palette[Appearance3Tokens.BACKGROUND]?.let(::appearance3Rgb))
        val withTints = appearance3Derive(palette, dark = true)
        assertTrue(appearance3Contrast(appearance3Rgb(withTints.getValue(Appearance3Tokens.ACCENT_TEXT)), 0x011627) >= 4.5)
    }

    @Test
    fun stringsKeepTheirSlashesAndCommas() {
        val text = """{"name":"a // not a comment, ]","colors":{"x":"/* nor this */"},}"""
        val theme = assertNotNull(appearance3ParseVsCodeTheme(text))
        assertEquals("a // not a comment, ]", theme.name)
        assertEquals("/* nor this */", theme.colors["x"])
    }

    @Test
    fun aLightThemeWithoutTypeIsToldByItsBackground() {
        val theme = assertNotNull(appearance3ParseVsCodeTheme("""{"colors":{"editor.background":"#FDFDFD"}}""", "Paper"))
        assertNull(theme.dark)
        assertEquals("Paper", theme.name)
        assertFalse(appearance3VsCodeIsDark(theme))
        assertEquals(false, appearance3ParseVsCodeTheme("""{"colors":{}}""", uiTheme = "vs")?.dark)
        assertNull(appearance3ParseVsCodeTheme("""{"tokenColors":[]}"""))
        assertNull(appearance3ParseVsCodeTheme("not json"))
    }

    private fun vsix(vararg entries: Pair<String, ByteArray>, stored: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                val entry = ZipEntry(name)
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.compressedSize = bytes.size.toLong()
                    entry.crc = java.util.zip.CRC32().also { it.update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val manifest = """{"name":"owl","displayName":"Owl Themes","contributes":{"themes":[
        {"label":"Owl Dark","uiTheme":"vs-dark","path":"./themes/dark.json"},
        {"label":"Escape","path":"../../etc/passwd.json"},
        {"label":"Script","path":"./out/extension.js"},
        {"label":"Missing","path":"./themes/none.json"}
    ]}}""".encodeToByteArray()

    @Test
    fun onlyTheContributedThemeJsonIsReadFromAVsix() {
        for (stored in listOf(false, true)) {
            val bytes = vsix(
                "extension/package.json" to manifest,
                "extension/themes/dark.json" to themeJsonc.encodeToByteArray(),
                "extension/out/extension.js" to "require('child_process')".encodeToByteArray(),
                "etc/passwd.json" to "{}".encodeToByteArray(),
                stored = stored,
            )
            val themes = Appearance3Vsix.themes(bytes)
            assertEquals(listOf("Owl Dark"), themes.map { it.label })
            assertEquals("vs-dark", themes.single().uiTheme)
            assertNotNull(appearance3ParseVsCodeTheme(themes.single().contents))
        }
    }

    @Test
    fun themePathsCannotLeaveTheExtension() {
        assertEquals("extension/themes/a.json", Appearance3Vsix.themeEntryName("./themes/a.json"))
        assertEquals("extension/themes/a.json", Appearance3Vsix.themeEntryName("themes\\a.json"))
        assertNull(Appearance3Vsix.themeEntryName("../a.json"))
        assertNull(Appearance3Vsix.themeEntryName("./themes/../../a.json"))
        assertNull(Appearance3Vsix.themeEntryName("./themes/a.js"))
        assertNull(Appearance3Vsix.themeEntryName(""))
    }

    @Test
    fun aZipBombStopsAtTheCap() {
        val huge = ByteArray(Appearance3Vsix.MAX_ENTRY + 1024) { ' '.code.toByte() }
        val bytes = vsix(
            "extension/package.json" to manifest,
            "extension/themes/dark.json" to huge,
        )
        assertTrue(bytes.size < 64 * 1024, "the test bomb is small compressed")
        assertEquals(emptyList(), Appearance3Vsix.themes(bytes))
    }

    @Test
    fun notAZipOrNoManifestFailsPlainly() {
        assertFailsWith<Appearance3VsixException> { Appearance3Vsix.themes("hello".encodeToByteArray()) }
        assertFailsWith<Appearance3VsixException> { Appearance3Vsix.themes(vsix("extension/readme.md" to "x".encodeToByteArray())) }
    }

    @Test
    fun marketplaceSearchAndDownloadGoOnlyWhereTheySay() = runTest {
        val vsixBytes = vsix("extension/package.json" to manifest, "extension/themes/dark.json" to themeJsonc.encodeToByteArray())
        val asked = mutableListOf<String>()
        val engine = MockEngine { request ->
            asked += "${request.method.value} ${request.url}"
            when {
                request.method == HttpMethod.Post && request.url.toString() == Appearance3Marketplace.GALLERY -> respond(
                    """{"results":[{"extensions":[
                        {"extensionName":"owl","displayName":"Owl Themes","shortDescription":"Colours","publisher":{"publisherName":"sarah","displayName":"Sarah"},
                         "statistics":[{"statisticName":"install","value":1234.0}],
                         "versions":[{"files":[{"assetType":"Microsoft.VisualStudio.Services.VSIXPackage","source":"https://cdn.example.test/owl.vsix"}]}]},
                        {"extensionName":"icons","displayName":"Material File Icons","tags":["icon-theme"],"publisher":{"publisherName":"p"}}
                    ]}]}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
                request.url.toString() == "https://cdn.example.test/owl.vsix" -> respond(vsixBytes, HttpStatusCode.OK)
                else -> respondError(HttpStatusCode.NotFound)
            }
        }
        val market = Appearance3Marketplace(HttpClient(engine) { install(HttpTimeout) })
        val found = market.search("owl")
        assertEquals(listOf("sarah.owl"), found.map { it.id })
        assertEquals(1234L, found.single().installs)
        val themes = market.themes("sarah.owl")
        assertEquals(listOf("Owl Dark"), themes.themes.map { it.label })
        assertEquals(3, asked.size)
        assertTrue(asked.all { it.contains("marketplace.visualstudio.com") || it.contains("cdn.example.test") })
        assertFailsWith<Appearance3VsixException> { market.themes("not an id") }
    }
}
