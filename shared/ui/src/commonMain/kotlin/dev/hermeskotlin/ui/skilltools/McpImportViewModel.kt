package dev.hermeskotlin.ui.skilltools

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.admin.McpAdminApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.skilltools.McpImportEntry
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminViewModel
import dev.hermeskotlin.ui.resources.*

/** Servers read out of a pasted README, added one after another once the user has seen exactly what will run. */
class McpImportViewModel(private val api: McpAdminApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    var onAdded: () -> Unit = {}

    override fun reset() = Unit
    override fun refresh() = Unit

    fun add(entries: List<Pair<String, McpImportEntry>>) = act("import", { url, p ->
        var added = 0
        for ((name, entry) in entries) {
            when (val r = api.add(url, p, entry.toDraft(name))) {
                is ApiResult.Success -> added++
                else -> return@act if (added == 0) @Suppress("UNCHECKED_CAST") (r as ApiResult<Int>) else ApiResult.Success(added)
            }
        }
        ApiResult.Success(added)
    }) { added ->
        notify(
            if (added == entries.size) AdminNotice(res = Res.string.st3_import_added, args = listOf(added))
            else AdminNotice(res = Res.string.st3_import_partly, args = listOf(added, entries.size), error = true),
        )
        onAdded()
    }
}
