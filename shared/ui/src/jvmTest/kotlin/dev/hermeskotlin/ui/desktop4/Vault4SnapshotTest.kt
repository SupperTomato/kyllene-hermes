package dev.hermeskotlin.ui.desktop4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.desktop4.HostClipboardDirection
import dev.hermeskotlin.core.desktop4.HostClipboardFailure
import dev.hermeskotlin.core.desktop4.HostClipboardWays
import dev.hermeskotlin.core.desktop4.LocalComputer4Step
import dev.hermeskotlin.core.desktop4.Vault4Note
import dev.hermeskotlin.core.desktop4.Vault4Scan
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** The notes vault in Night and Dawn: the graph, a note, editing with [[ completion, the wide desktop layout, the cover screen and the folder picker. */
class Vault4SnapshotTest {
    private val modes = listOf("night" to true, "dawn" to false)

    private val notes = listOf(
        Vault4Note("/n/Home.md", "Home.md", "# Home\n\nStart with [[Garden plan]], [[Reading list]] and [[Weekly review]].\n\n- Ideas go in [[Inbox]]"),
        Vault4Note("/n/Projects/Garden plan.md", "Projects/Garden plan.md", "# Garden plan\n\nBeds: see [[Seeds]] and [[Compost]]. Back to [[Home]]."),
        Vault4Note("/n/Projects/Seeds.md", "Projects/Seeds.md", "Order from the list in [[Garden plan]]."),
        Vault4Note("/n/Projects/Compost.md", "Projects/Compost.md", "Turn weekly. [[Garden plan]]"),
        Vault4Note("/n/Reading/Reading list.md", "Reading/Reading list.md", "- [[On soil]]\n- [[Field notes]]"),
        Vault4Note("/n/Reading/On soil.md", "Reading/On soil.md", "Notes on [[Compost]]."),
        Vault4Note("/n/Reading/Field notes.md", "Reading/Field notes.md", "Linked from [[Reading list]]. See [[Nowhere yet]]."),
        Vault4Note("/n/Journal/Weekly review.md", "Journal/Weekly review.md", "Check [[Inbox]] and [[Garden plan]]."),
        Vault4Note("/n/Inbox.md", "Inbox.md", "Loose ideas. [[Home]]"),
    )

    private fun model(select: String? = null, edit: Boolean = false): Vault4Model {
        val model = Vault4Model(files = null, scope = CoroutineScope(Dispatchers.Unconfined))
        runBlocking { model.show(Vault4Scan(notes, root = "/home/fixture/Notes")) }
        model.folder = "~/Notes"
        select?.let { name -> model.select(model.index!!.notes.indexOfFirst { it.name == name }) }
        if (edit) {
            model.startEditing()
            model.draft.edit { append("\n\nNext: [[Gar") }
        }
        return model
    }

    @Test
    fun drawsTheNotesVault() {
        for ((mode, dark) in modes) {
            val scenes = listOf(
                Triple("graph", 412, 900) to model(),
                Triple("note", 412, 900) to model("Garden plan"),
                Triple("edit", 412, 900) to model("Home", edit = true),
                Triple("wide", 1100, 760) to model("Garden plan"),
                Triple("cover", 340, 350) to model(),
            )
            for ((size, m) in scenes) {
                val (name, width, height) = size
                if (name == "cover") m.tab = Vault4Tab.Notes
                val file = magpieLunaSnapshot("desktop4-vault-$name-$mode", widthDp = width, heightDp = height, dark = dark) {
                    Vault4Screen(m, onOpenFolder = {})
                }
                assertTrue(file.length() > 1000, "nothing drawn to $file")
            }
        }
    }

    @Test
    fun drawsTheFolderPicker() {
        for ((mode, dark) in modes) {
            val m = Vault4Model(files = null, scope = CoroutineScope(Dispatchers.Unconfined))
            val file = magpieLunaSnapshot("desktop4-vault-picker-$mode", widthDp = 360, heightDp = 600, dark = dark) { Vault4Screen(m, onOpenFolder = {}) }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }
}
