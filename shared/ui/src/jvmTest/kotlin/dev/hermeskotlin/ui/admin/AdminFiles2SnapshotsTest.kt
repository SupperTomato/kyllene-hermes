package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.cron.CronMonitorMode
import dev.hermeskotlin.core.files.FileSaveOutcome
import dev.hermeskotlin.core.journey.JourneyNode
import dev.hermeskotlin.core.media.FileText
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.ui.chat.FileEditToolbar
import dev.hermeskotlin.ui.chat.FileEditor
import dev.hermeskotlin.ui.chat.FileEditorField
import dev.hermeskotlin.ui.chat.FileSaver
import dev.hermeskotlin.ui.journey.JourneyEditOutcome
import dev.hermeskotlin.ui.journey.JourneyEdits
import dev.hermeskotlin.ui.journey.JourneyNodeEditing
import dev.hermeskotlin.ui.journey.JourneyNodeEditor
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import dev.hermeskotlin.ui.sessions.CronAdvancedForm
import dev.hermeskotlin.ui.sessions.CronAdvancedSection
import kotlin.test.Test
import kotlin.test.assertTrue

/** Pictures of the round-2 gateway admin and files screens, for a look without a device. */
class AdminFiles2SnapshotsTest {

    @Test
    fun theFileEditor() {
        val file = GatewayFile("/opt/data/SOUL.md")
        val shot = magpieSnapshot("af2-file-editor", heightDp = 520) {
            val scope = rememberCoroutineScope()
            val editor = remember {
                FileEditor(file, FileSaver { _, _, _, _ -> FileSaveOutcome.Unchanged }, scope) { _, _ -> }.apply {
                    start(FileText("# Soul\n\nBe brief, kind and exact.\n", 34, truncated = false, binary = false))
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth()) { FileEditToolbar(editor) }
                Box(Modifier.fillMaxWidth().height(380.dp)) { FileEditorField(editor, file.name) }
            }
        }
        assertTrue(shot.length() > 0)
    }

    @Test
    fun theJobEditorsAdvancedSection() {
        val shot = magpieSnapshot("af2-cron-advanced", heightDp = 900) {
            val form = remember {
                CronAdvancedForm().apply {
                    expanded = true
                    monitorMode = CronMonitorMode.Url
                    continuity = true
                }
            }
            Column(Modifier.padding(16.dp)) { CronAdvancedSection(form, enabled = true) }
        }
        assertTrue(shot.length() > 0)
    }

    @Test
    fun aMemoryBeingEdited() {
        val node = JourneyNode(id = "memory:MEMORY.md:0", label = "Prefers tea in the morning", kind = "memory", memorySource = "MEMORY.md")
        val shot = magpieSnapshot("af2-journey-edit", heightDp = 420, dark = true) {
            val editing = remember { JourneyNodeEditing(node).apply { start("Prefers green tea in the morning.") } }
            val edits = remember {
                object : JourneyEdits {
                    override suspend fun save(node: JourneyNode, content: String) = JourneyEditOutcome.Done(null)

                    override suspend fun delete(node: JourneyNode) = JourneyEditOutcome.Done(null)
                }
            }
            JourneyNodeEditor(node, editing, edits) {}
        }
        assertTrue(shot.length() > 0)
    }
}
