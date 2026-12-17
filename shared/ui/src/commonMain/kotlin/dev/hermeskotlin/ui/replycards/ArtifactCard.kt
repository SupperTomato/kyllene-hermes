package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.File
import com.composables.icons.lucide.FileCode
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PenTool
import com.composables.icons.lucide.Play
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.ReplyArtifacts
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.ReplyFence
import dev.hermeskotlin.ui.chat.HtmlBody
import dev.hermeskotlin.ui.chat.WidgetWebView
import dev.hermeskotlin.ui.chat.rememberWidgetTheme
import dev.hermeskotlin.ui.chat.svgDocument
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * A whole HTML page or SVG drawing from a reply, as a compact card instead of its hundreds of lines: its title and
 * size, and Open, which shows it in the app's sandboxed viewer only then (the `::preview` widget's: its own opaque
 * origin, no files, cookies, storage, gateway session or network). Save as mini-app is in the reply's ⋯ menu.
 */
@Composable
internal fun ArtifactCard(artifact: ReplyArtifacts.Artifact, fence: ReplyFence) {
    var open by remember { mutableStateOf(false) }
    val html = artifact.kind == ReplyArtifacts.Kind.Html
    val kindName = stringResource(if (html) Res.string.rcards_artifact_html else Res.string.rcards_artifact_svg)
    val title = artifact.title ?: kindName
    FenceCardFrame(title, if (html) Lucide.FileCode else Lucide.PenTool, fence.code, fence.language, fence.style) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(kindName, style = Theme[typography][bodySmall], color = Theme[colors][text])
                Text(org.jetbrains.compose.resources.pluralStringResource(Res.plurals.rcards_artifact_lines, artifact.lines, artifact.lines), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                Text(stringResource(Res.string.rcards_artifact_sandbox), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            Button(stringResource(Res.string.rcards_open), onClick = { open = true }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Play)
        }
    }
    if (open) ArtifactViewer(title, artifact, onClose = { open = false })
}

/** The artifact in the sandboxed viewer: a page in the widget WebView (scripts, no network), a drawing as a picture. */
@Composable
internal fun ArtifactViewer(title: String, artifact: ReplyArtifacts.Artifact, onClose: () -> Unit) {
    var problem by remember { mutableStateOf<String?>(null) }
    Dialog(
        visible = true,
        onDismissRequest = onClose,
        title = title,
        actions = { Button(stringResource(Res.string.rcards_close), onClick = onClose, variant = ButtonVariant.Ghost) },
    ) {
        val theme = rememberWidgetTheme()
        val box = Modifier.fillMaxWidth().height(460.dp)
        when (artifact.kind) {
            ReplyArtifacts.Kind.Html -> {
                if (problem == null) {
                    WidgetWebView(artifact.code, theme, title, box, onReport = {}, onFailure = { problem = it })
                }
            }
            ReplyArtifacts.Kind.Svg -> {
                val doc = remember(artifact.code) { svgDocument(artifact.code) }
                if (!HtmlBody(doc, theme, box)) {
                    Text(stringResource(Res.string.rcards_viewer_unavailable), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                }
            }
        }
        problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary]) }
    }
}

/** A file tree: a row per entry, indented by depth, a folder or file icon, and its comment quieter after it. */
@Composable
internal fun FileTreeView(rows: List<ReplyArtifacts.TreeRow>) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        rows.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width((row.depth * 14).dp))
                UnstyledIcon(
                    if (row.folder) Lucide.Folder else Lucide.File,
                    contentDescription = null,
                    tint = if (row.folder) Theme[colors][accentText] else Theme[colors][textTertiary],
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    row.name + if (row.folder) "/" else "",
                    style = Theme[typography][code],
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (row.note.isNotEmpty()) {
                    Text("  # " + row.note, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
