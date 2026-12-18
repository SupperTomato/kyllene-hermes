package dev.hermeskotlin.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.w3c.dom.Element

/**
 * The app is called Luna. No string resource, in any of the app's catalogues and languages, may still call it by
 * its old names (Kyllene, or Herald from before that), and every launcher label (`app_name`) is Luna.
 *
 * Allowed, because they aren't the app's name: the credit line on About (`luna_credit_based_on`), and identifiers a
 * string quotes as they are: the gateway plugins' names (herald-push and the kyllene-… ones), files the app keeps on the
 * gateway, the reply-tile token, and the cron job name the app finds its daily brief by. Comments (translator notes,
 * which may quote class names) aren't read here.
 */
class LunaNameGuardTest {
    private val repo = File("../..").canonicalFile

    private val oldName = Regex("Kyllene|Herald", RegexOption.IGNORE_CASE)

    /** Identifiers kept on purpose (see the class doc); everything else naming the old app fails. */
    private val identifiers = listOf(
        "herald-push",
        "kyllene-reply-cards",
        "kyllene-proactive",
        "kyllene-approval-rules",
        "kyllene-hook-push.py",
        ".kyllene-phone/",
        ".kyllene-sync/",
        "\u27E6kyllene:",
        "Kyllene: daily brief",
    )

    private val creditKey = "luna_credit_based_on"

    private fun catalogues(): List<File> {
        val roots = listOf(
            File(repo, "shared/ui/src/commonMain/composeResources"),
            File(repo, "desktopApp/src/jvmMain/composeResources"),
        ) + listOf("androidApp", "wearApp").flatMap { app ->
            File(repo, "$app/src").listFiles { f -> f.isDirectory }.orEmpty().map { File(it, "res") }
        }
        return roots.filter { it.isDirectory }.flatMap { root ->
            root.listFiles { f -> f.isDirectory && (f.name == "values" || f.name.startsWith("values-")) }.orEmpty().flatMap { dir ->
                dir.listFiles { f -> f.extension == "xml" }.orEmpty().toList()
            }
        }
    }

    /** Each translatable text in [file] (strings, plurals' items, arrays' items) by its name, plus `app_name`. */
    private fun texts(file: File): List<Pair<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = mutableListOf<Pair<String, String>>()
        for (tag in listOf("string", "plurals", "string-array")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as Element
                val name = e.getAttribute("name")
                if (e.getAttribute("translatable") == "false" && name != "app_name") continue
                out += name to e.textContent
            }
        }
        return out
    }

    @Test
    fun noStringCallsTheAppByItsOldName() {
        val files = catalogues()
        assertTrue(files.size > 300, "Found only ${files.size} string files under ${repo.path}")
        val problems = mutableListOf<String>()
        var credits = 0
        files.forEach { file ->
            texts(file).forEach { (name, text) ->
                if (name == creditKey) {
                    credits++
                    if (oldName.findAll(text).count() != 1) problems += "${file.parentFile.name}/${file.name}: $name should name the old app once"
                    return@forEach
                }
                val rest = identifiers.fold(text) { acc, id -> acc.replace(id, "") }
                if (oldName.containsMatchIn(rest)) problems += "${file.parentFile.name}/${file.name}: $name: $text"
            }
        }
        assertEquals(7, credits, "The credit line should be in all 7 languages")
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    @Test
    fun everyLauncherLabelIsLuna() {
        fun appName(path: String): String? = texts(File(repo, path)).firstOrNull { it.first == "app_name" }?.second
        assertEquals("Luna", appName("androidApp/src/main/res/values/strings.xml"))
        assertEquals("Luna Dev", appName("androidApp/src/dev/res/values/strings.xml"))
        assertEquals("Luna", appName("wearApp/src/main/res/values/strings.xml"))
    }
}
