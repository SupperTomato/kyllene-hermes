package dev.hermeskotlin.ui.files4

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import dev.hermeskotlin.core.admin.KanbanBoard
import dev.hermeskotlin.core.admin.KanbanBoards
import dev.hermeskotlin.core.chat.DocumentOrigin
import dev.hermeskotlin.core.chat.SessionDocument
import dev.hermeskotlin.core.files4.ChatFiles4Older
import dev.hermeskotlin.core.kanban4.Kanban4Attachment
import dev.hermeskotlin.core.kanban4.Kanban4BoardView
import dev.hermeskotlin.core.kanban4.Kanban4Column
import dev.hermeskotlin.core.kanban4.Kanban4Comment
import dev.hermeskotlin.core.kanban4.Kanban4Event
import dev.hermeskotlin.core.kanban4.Kanban4Progress
import dev.hermeskotlin.core.kanban4.Kanban4Run
import dev.hermeskotlin.core.kanban4.Kanban4Task
import dev.hermeskotlin.core.kanban4.Kanban4TaskDetail
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.ui.admin.AdminScaffold
import dev.hermeskotlin.ui.admin.Kanban4BoardView
import dev.hermeskotlin.ui.admin.Kanban4TaskDetailView
import dev.hermeskotlin.ui.admin.Kanban4UiState
import dev.hermeskotlin.ui.chat.ChatFiles4Footer
import dev.hermeskotlin.ui.chat.ChatFiles4Grid
import dev.hermeskotlin.ui.chat.ChatFiles4Thumbnails
import dev.hermeskotlin.ui.chat.FolderPageFrame
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertTrue

/** The new screens of round 4's files4 area in Night and Dawn, at phone width (and the cover's 340×350 dp for the board). */
class Files4SnapshotsTest {

    private val docs = listOf(
        SessionDocument("garden-plan.docx", DocumentOrigin.Produced, false, GatewayFile("/srv/out/garden-plan.docx")),
        SessionDocument("chart.png", DocumentOrigin.Produced, true, GatewayFile("/srv/out/chart.png")),
        SessionDocument("costs-for-the-whole-summer-season.xlsx", DocumentOrigin.Produced, false, GatewayFile("/srv/out/costs.xlsx")),
        SessionDocument("photo.jpg", DocumentOrigin.Sent, true, GatewayFile("/srv/in/photo.jpg")),
        SessionDocument("notes.md", DocumentOrigin.Sent, false, null),
    )

    private val board = Kanban4BoardView(
        columns = listOf(
            Kanban4Column("todo", listOf(Kanban4Task("t_1", "Write the release notes", status = "todo", assignee = "writer"))),
            Kanban4Column(
                "ready",
                listOf(
                    Kanban4Task(
                        "t_2", "Check the fixture gateway’s backups after the move", status = "ready", assignee = "ops", priority = 2, commentCount = 3,
                        progress = Kanban4Progress(1, 4), createdAt = 1_000, latestSummary = "Two of four volumes checked; the rest wait for the weekend window.",
                        warnings = buildJsonObject { put("count", JsonPrimitive(1)) },
                    ),
                    Kanban4Task("t_3", "Tidy the docs folder", status = "ready", createdAt = 4_000),
                ),
            ),
            Kanban4Column("running", listOf(Kanban4Task("t_4", "Summarise the week", status = "running", assignee = "writer", startedAt = 5_000))),
            Kanban4Column("done", List(5) { Kanban4Task("t_d$it", "Done $it", status = "done") }),
        ),
        assignees = listOf("ops", "writer"),
        latestEventId = 40,
        now = 8_000,
    )

    private val state = Kanban4UiState(
        boards = KanbanBoards(listOf(KanbanBoard("default", "Default", current = true, total = 9), KanbanBoard("q1", "Q1 launch", total = 4)), current = "default"),
        view = board,
        lane = "ready",
        live = true,
    )

    private fun both(name: String, widthDp: Int = 360, heightDp: Int = 800, content: @androidx.compose.runtime.Composable () -> Unit) {
        for ((mode, dark) in listOf("night" to true, "dawn" to false)) {
            val file = magpieLunaSnapshot("files4-$name-$mode", widthDp = widthDp, heightDp = heightDp, dark = dark, content = content)
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun chatFilesGrid() = both("chat-files-grid") {
        FolderPageFrame {
            SubpageHeader("Files", onBack = {})
            ChatFiles4Grid(docs, ChatFiles4Thumbnails(), { null }, {}, Modifier.fillMaxWidth().weight(1f)) {
                ChatFiles4Footer(available = true, older = null, loading = false, onMore = {})
            }
        }
    }

    @Test
    fun chatFilesGridAtTheStart() = both("chat-files-grid-all", heightDp = 520) {
        FolderPageFrame {
            SubpageHeader("Files", onBack = {})
            ChatFiles4Grid(docs.take(2), ChatFiles4Thumbnails(), { null }, {}, Modifier.fillMaxWidth().weight(1f)) {
                ChatFiles4Footer(available = true, older = ChatFiles4Older(emptyList(), hasOlder = false, failed = false), loading = false, onMore = {})
            }
        }
    }

    @Test
    fun kanbanBoard() {
        both("kanban-board", heightDp = 1200) {
            AdminScaffold("Board", onBack = {}, onRefresh = {}) {
                Kanban4BoardView(state, busy = false, onPickBoard = {}, onPickLane = {}, onOpen = {}, onNewTask = {}, onNewBoard = {}, onRename = { _, _ -> }, onArchive = { _, _ -> }, onMove = {})
            }
        }
        both("kanban-board-cover", widthDp = 340, heightDp = 350) {
            AdminScaffold("Board", onBack = {}, onRefresh = {}) {
                Kanban4BoardView(state, busy = false, onPickBoard = {}, onPickLane = {}, onOpen = {}, onNewTask = {}, onNewBoard = {}, onRename = { _, _ -> }, onArchive = { _, _ -> }, onMove = {})
            }
        }
    }

    @Test
    fun kanbanTaskSheet() = both("kanban-task", heightDp = 1300) {
        val task = board.task("t_2")!!
        val detail = Kanban4TaskDetail(
            task = task.copy(body = "Look at each volume’s last snapshot and note anything older than a day."),
            comments = listOf(Kanban4Comment(1, "ops", "Volumes 1 and 2 look fine.", 6_000)),
            events = listOf(Kanban4Event(1, "t_2", kind = "created", createdAt = 1_000), Kanban4Event(2, "t_2", kind = "assigned", createdAt = 2_000)),
            attachments = listOf(Kanban4Attachment(1, "volumes.csv", size = 2_048, storedPath = "/srv/kanban/volumes.csv")),
            runs = listOf(Kanban4Run(7, "ops", "done", startedAt = 3_000, outcome = "blocked", summary = "Waiting for the weekend window.")),
        )
        AdminScaffold(task.title, onBack = {}, subtitle = task.id) {
            Kanban4TaskDetailView(task = detail.task, detail = detail, now = 8_000, busy = false, onMove = {}, canMove = true, onAssign = {}, onComment = {}, onFile = {})
        }
    }
}
