package dev.hermeskotlin.ui.desktop4

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.stroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.List as ListIcon
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.Waypoints
import com.composables.icons.lucide.ZoomOut
import com.composables.icons.lucide.Link2
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.desktop4.Vault4Index
import dev.hermeskotlin.core.desktop4.Vault4Note
import dev.hermeskotlin.core.desktop4.vault4OpenLink
import dev.hermeskotlin.core.desktop4.vault4LinkHref
import dev.hermeskotlin.core.desktop4.vault4LinkTarget
import dev.hermeskotlin.core.desktop4.vault4PreviewMarkdown
import dev.hermeskotlin.core.desktop4.Vault4Files
import dev.hermeskotlin.core.desktop4.vault4Gateway
import dev.hermeskotlin.core.files.FilesManagerApi
import dev.hermeskotlin.core.files.GatewayFolders
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.LocalFileLinks
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.Surface
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.fade
import dev.hermeskotlin.designsystem.heading
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.lunaSeriesTints
import dev.hermeskotlin.designsystem.surfaceElevated
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.math.sqrt
import dev.hermeskotlin.designsystem.text as textColor

/** The notes vault page for [gateway]: picks the folder, then shows the graph, the notes and the open note. */
@Composable
internal fun Vault4Page(gateway: String, profile: String?) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val store = remember(koin) { runCatching { koin?.getOrNull<SettingsStore>() }.getOrNull() }
    val files = remember(koin, gateway, profile) {
        runCatching {
            val url = GatewayUrl.parseOrNull(gateway) ?: return@runCatching null
            val folders = koin?.getOrNull<GatewayFolders>() ?: return@runCatching null
            val media = koin?.getOrNull<MediaApi>() ?: return@runCatching null
            val manager = koin?.getOrNull<FilesManagerApi>() ?: return@runCatching null
            Vault4Files(vault4Gateway(folders, media, manager, url, profile))
        }.getOrNull()
    }
    val scope = rememberCoroutineScope()
    val model = remember(files) { Vault4Model(files, scope) }
    val saved = store?.settings?.collectAsState()?.value?.desktop4?.vaultFolder.orEmpty()
    // Settings load after the page opens: the saved folder is read once it's there.
    LaunchedEffect(model, saved) { if (saved.isNotBlank() && model.scan == null && !model.loading) model.open(saved) }
    Vault4Screen(model, onOpenFolder = { folder ->
        store?.update { it.copy(desktop4 = it.desktop4.copy(vaultFolder = folder.trim())) }
        model.open(folder)
    })
}

/** The page drawn from [model] (also for the snapshots, with a model filled from invented notes). */
@Composable
internal fun Vault4Screen(model: Vault4Model, onOpenFolder: (String) -> Unit) {
    var picking by remember(model) { mutableStateOf(false) }
    val scan = model.scan
    // A short window (the cover screen) gives the notes the room the folder and the counts would take.
    val compact = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
    Desktop4Scaffold(
        stringResource(Res.string.d4_vault_title),
        subtitle = scan?.root?.takeIf { it.isNotEmpty() && !picking && !compact },
        maxWidth = 1200.dp,
        scroll = false,
        actions = {
            if (scan != null && !picking) {
                // On the cover screen the Graph / Notes switch is this one button, leaving the notes the room.
                if (compact && model.note == null) {
                    val graph = model.tab == Vault4Tab.Graph
                    IconButton(
                        if (graph) Lucide.ListIcon else Lucide.Waypoints,
                        stringResource(if (graph) Res.string.d4_vault_tab_notes else Res.string.d4_vault_tab_graph),
                        onClick = { model.tab = if (graph) Vault4Tab.Notes else Vault4Tab.Graph },
                    )
                }
                IconButton(Lucide.FilePlus, stringResource(Res.string.d4_vault_new), onClick = {
                    model.nameField.setTextAndPlaceCursorAtEnd("")
                    model.ask = Vault4Ask.New
                })
                IconButton(Lucide.RefreshCw, stringResource(Res.string.d4_vault_refresh), onClick = { model.open(model.folder) }, enabled = !model.loading)
                IconButton(Lucide.FolderOpen, stringResource(Res.string.d4_vault_change), onClick = { picking = true })
            }
        },
    ) {
        when {
            scan == null && !model.loading || picking -> Vault4FolderPicker(model.folder) { folder ->
                picking = false
                onOpenFolder(folder)
            }
            model.loading && scan == null -> Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner()
                Text(stringResource(Res.string.d4_vault_loading), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            }
            scan?.problem != null -> Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.d4_vault_problem, scan.detail ?: scan.problem?.name.orEmpty()), style = Theme[typography][bodySmall], color = Theme[colors][danger])
                Button(stringResource(Res.string.d4_vault_change), onClick = { picking = true }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            }
            else -> Vault4Body(model, compact)
        }
    }
    Vault4Dialogs(model)
}

@Composable
private fun Vault4FolderPicker(current: String, onOpen: (String) -> Unit) {
    val field = remember { TextFieldState(current.ifBlank { "~/" }) }
    Surface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                field,
                label = stringResource(Res.string.d4_vault_folder_label),
                placeholder = "~/Notes",
                supportingText = stringResource(Res.string.d4_vault_folder_hint),
                leadingIcon = Lucide.FolderOpen,
                onKeyboardAction = { onOpen(field.text.toString()) },
            )
            Button(
                stringResource(Res.string.d4_vault_open),
                onClick = { onOpen(field.text.toString()) },
                enabled = field.text.isNotBlank(),
                size = ButtonSize.Small,
            )
        }
    }
}

@Composable
private fun Vault4Body(model: Vault4Model, compact: Boolean = false) {
    val index = model.index ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        val note = model.note
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!compact || model.notice != null) Vault4Status(model)
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1.15f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) { Vault4Browse(model, index, fill = true) }
                    Surface(Modifier.weight(1f).fillMaxHeight()) {
                        if (note != null) Vault4NotePane(model, index, note, wide = true)
                        else Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(Res.string.d4_vault_pick), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                        }
                    }
                }
            } else if (note != null) {
                Surface(Modifier.fillMaxSize()) { Vault4NotePane(model, index, note, wide = false) }
            } else {
                // Alone on a phone or the cover screen, the graph or the list takes what's left of the page and scrolls.
                Vault4Browse(model, index, fill = true, tabs = !compact)
            }
        }
    }
}

@Composable
private fun Vault4Status(model: Vault4Model) {
    val scan = model.scan ?: return
    val index = model.index ?: return
    val notice = model.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(6_000)
            if (model.notice == notice) model.notice = null
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(Res.string.d4_vault_stats, index.notes.size, index.linkedPairs) +
                if (scan.capped) " · " + stringResource(Res.string.d4_vault_capped, index.notes.size) else "",
            style = Theme[typography][caption],
            color = Theme[colors][textSecondary],
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (model.loading) Spinner(Modifier.size(14.dp))
        if (notice != null) {
            val failed = notice.kind.name.endsWith("Failed") || notice.kind == Vault4Notice.Kind.Exists ||
                notice.kind == Vault4Notice.Kind.BadName || notice.kind == Vault4Notice.Kind.TooLarge || notice.kind == Vault4Notice.Kind.RenameSkipped
            Text(
                vault4NoticeText(notice),
                style = Theme[typography][caption],
                color = if (failed) Theme[colors][danger] else Theme[colors][success],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun ColumnScope.Vault4Browse(model: Vault4Model, index: Vault4Index, fill: Boolean, tabs: Boolean = true) {
    val graphLabel = stringResource(Res.string.d4_vault_tab_graph)
    val notesLabel = stringResource(Res.string.d4_vault_tab_notes)
    if (tabs) SegmentedControl(
        options = Vault4Tab.entries,
        selected = model.tab,
        onSelect = { model.tab = it },
        optionLabel = { if (it == Vault4Tab.Graph) graphLabel else notesLabel },
        optionBadge = { if (it == Vault4Tab.Notes) index.notes.size.toString() else null },
    )
    when (model.tab) {
        // The graph or the list takes the rest of the column's height.
        Vault4Tab.Graph -> Vault4GraphCard(index, model.positions, model.selected, onSelect = model::select, modifier = if (fill) Modifier.weight(1f) else Modifier, fill = fill)
        Vault4Tab.Notes -> Vault4NoteList(index, model.search, model.selected, onSelect = model::select, modifier = if (fill) Modifier.weight(1f) else Modifier)
    }
}

/** The graph with its zoom buttons and its folders' colours. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Vault4GraphCard(
    index: Vault4Index,
    positions: List<Pair<Float, Float>>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
) {
    var scale by remember(index) { mutableStateOf(1f) }
    var offset by remember(index) { mutableStateOf(Offset.Zero) }
    Surface(modifier.fillMaxWidth().then(if (fill) Modifier else Modifier.heightIn(min = 260.dp))) {
        Column(Modifier.padding(8.dp).then(if (fill) Modifier.fillMaxHeight() else Modifier)) {
            Box(Modifier.fillMaxWidth().then(if (fill) Modifier.weight(1f) else Modifier.height(380.dp))) {
                Vault4Graph(index, positions, selected, onSelect, scale, offset, onTransform = { s, o -> scale = s; offset = o }, modifier = Modifier.fillMaxSize())
                Row(Modifier.align(Alignment.TopEnd)) {
                    IconButton(Lucide.ZoomIn, stringResource(Res.string.d4_vault_zoom_in), onClick = { scale = (scale * 1.3f).coerceAtMost(6f) })
                    IconButton(Lucide.ZoomOut, stringResource(Res.string.d4_vault_zoom_out), onClick = { scale = (scale / 1.3f).coerceAtLeast(0.4f) })
                    IconButton(Lucide.Maximize2, stringResource(Res.string.d4_vault_fit), onClick = { scale = 1f; offset = Offset.Zero })
                }
            }
            val tints = lunaSeriesTints.map { Theme[colors][it] }
            if (index.regions.size > 1) {
                FlowRow(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    index.regions.forEachIndexed { i, region ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(tints[i % tints.size]))
                            Text(region.ifEmpty { stringResource(Res.string.d4_vault_top) }, style = Theme[typography][caption], color = Theme[colors][textSecondary])
                        }
                    }
                }
            }
        }
    }
}

/**
 * Notes as dots coloured by their top folder (sized by how many links they have), links as lines; the open note and
 * its links in the accent. Drag to move, pinch to zoom, tap a dot to open its note. Adapted from mr-september/
 * hermes-plexus (MIT) src/graph-view.tsx.
 */
@Composable
internal fun Vault4Graph(
    index: Vault4Index,
    positions: List<Pair<Float, Float>>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    scale: Float,
    offset: Offset,
    onTransform: (Float, Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tints = lunaSeriesTints.map { Theme[colors][it] }
    val accentColor = Theme[colors][accent]
    val edgeColor = Theme[colors][textTertiary]
    val labelColor = Theme[colors][textColor]
    val haloColor = Theme[colors][surfaceElevated]
    val labelStyle = Theme[typography][caption]
    val measurer = rememberTextMeasurer()
    val near = remember(index, selected) { selected?.let { (index.outgoing(it) + index.backlinks(it) + it).toSet() }.orEmpty() }
    val labelled = remember(index, selected) {
        if (index.notes.size <= 40) index.notes.indices.toSet()
        else index.notes.indices.sortedByDescending { index.degree[it] }.take(24).toSet() + near
    }
    val regionOf = remember(index) { index.notes.map { index.regions.indexOf(it.region).coerceAtLeast(0) } }
    val currentScale by androidx.compose.runtime.rememberUpdatedState(scale)
    val currentOffset by androidx.compose.runtime.rememberUpdatedState(offset)
    Canvas(
        modifier.clipToBounds()
            .pointerInput(index) {
                detectTransformGestures { _, pan, zoom, _ ->
                    onTransform((currentScale * zoom).coerceIn(0.4f, 6f), currentOffset + pan)
                }
            }
            .pointerInput(index, positions) {
                detectTapGestures { tap ->
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val center = Offset(w / 2, h / 2)
                    var best: Int? = null
                    var bestDistance = 28.dp.toPx()
                    positions.forEachIndexed { i, (x, y) ->
                        val p = (Offset(x * w, y * h) - center) * currentScale + center + currentOffset
                        val d = (p - tap).getDistance()
                        if (d < bestDistance) {
                            bestDistance = d
                            best = i
                        }
                    }
                    best?.let(onSelect)
                }
            },
    ) {
        if (positions.size != index.notes.size) return@Canvas
        val center = Offset(size.width / 2, size.height / 2)
        fun at(i: Int) = (Offset(positions[i].first * size.width, positions[i].second * size.height) - center) * scale + center + offset
        for ((a, b) in index.edges) {
            val lit = selected != null && (a == selected || b == selected)
            drawLine(
                if (lit) accentColor else edgeColor.fade(if (selected == null) 0.75f else 0.5f),
                at(a),
                at(b),
                strokeWidth = (if (lit) 1.8f else 1.2f).dp.toPx(),
            )
        }
        for (i in index.notes.indices) {
            val r = (3.5f + sqrt(index.degree[i].toFloat()) * 1.7f).coerceAtMost(11f).dp.toPx()
            val color = if (i == selected) accentColor else tints[regionOf[i] % tints.size]
            val dim = selected != null && i !in near
            drawCircle(if (dim) color.fade(0.6f) else color, r, at(i))
            if (i == selected) drawCircle(accentColor.fade(0.35f), r + 5.dp.toPx(), at(i), style = Stroke(2.dp.toPx()))
        }
        for (i in labelled) {
            val name = index.notes[i].name.let { if (it.length > 28) it.take(27) + "…" else it }
            val dim = selected != null && i !in near
            val layout = measurer.measure(name, labelStyle.copy(color = (if (i == selected) accentColor else labelColor).let { if (dim) it.fade(0.75f) else it }))
            val p = at(i)
            val r = (3.5f + sqrt(index.degree[i].toFloat()) * 1.7f).coerceAtMost(11f).dp.toPx()
            val topLeft = Offset(p.x - layout.size.width / 2f, p.y + r + 3.dp.toPx())
            // A halo under the name, so the lines crossing it don't strike it through.
            val pad = 3.dp.toPx()
            drawRoundRect(
                haloColor.fade(0.85f),
                topLeft = Offset(topLeft.x - pad, topLeft.y - pad / 2),
                size = androidx.compose.ui.geometry.Size(layout.size.width + pad * 2, layout.size.height + pad),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(pad * 2, pad * 2),
            )
            drawText(layout, topLeft = topLeft)
        }
    }
}

/** The notes by name, with a search; each row shows its folder and how many notes link to it. */
@Composable
internal fun Vault4NoteList(index: Vault4Index, search: TextFieldState, selected: Int?, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val query = search.text.toString().trim().lowercase()
    val shown = remember(index, query) {
        index.notes.indices.filter { query.isEmpty() || query in index.notes[it].name.lowercase() || query in index.notes[it].folder.lowercase() }
            .sortedBy { index.notes[it].name.lowercase() }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(search, placeholder = stringResource(Res.string.d4_vault_search), leadingIcon = Lucide.Search, clearable = true)
        Surface(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            val list = rememberLazyListState()
            val line = Theme[colors][stroke]
            val backlinksLabel = stringResource(Res.string.d4_vault_backlinks)
            LazyColumn(
                Modifier.fillMaxWidth().vault4ListFade(list),
                state = list,
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                itemsIndexed(shown, key = { _, i -> index.notes[i].path }) { row, i ->
                    val note = index.notes[i]
                    val backlinks = index.backlinks(i).size
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).clickable { onSelect(i) }
                            .background(if (i == selected) Theme[colors][accent].fade(0.14f) else Color.Transparent)
                            // A hairline between rows, inset to the text, so each note reads as its own row.
                            .drawBehind { if (row > 0) drawLine(line, Offset(14.dp.toPx(), 0f), Offset(size.width - 14.dp.toPx(), 0f), 1.dp.toPx()) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(note.name, style = Theme[typography][label], color = Theme[colors][textColor], maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (note.folder.isNotEmpty()) {
                                Text(note.folder, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        // How many notes link here, beside a link icon, in a column of its own so the counts line up.
                        Row(
                            Modifier.widthIn(min = 36.dp).semantics(mergeDescendants = true) {},
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (backlinks > 0) {
                                UnstyledIcon(Lucide.Link2, contentDescription = backlinksLabel, tint = Theme[colors][textSecondary], modifier = Modifier.size(14.dp))
                                Text(backlinks.toString(), style = Theme[typography][caption].copy(fontFeatureSettings = "tnum"), color = Theme[colors][textSecondary])
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Fades the list's last row to a faint peek, with a hairline, while there are more rows below. */
@Composable
private fun Modifier.vault4ListFade(list: LazyListState): Modifier {
    val line = Theme[colors][stroke]
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (list.canScrollForward) {
            val reach = 32.dp.toPx().coerceAtMost(size.height / 3)
            drawRect(
                Brush.verticalGradient(0f to Color.Black, 1f to Color.Black.copy(alpha = 0.2f), startY = size.height - reach, endY = size.height),
                topLeft = Offset(0f, size.height - reach),
                size = androidx.compose.ui.geometry.Size(size.width, reach),
                blendMode = BlendMode.DstIn,
            )
            drawRect(line, topLeft = Offset(0f, size.height - 1.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()))
        }
    }
}

/** The open note: read (Markdown) or edit (with `[[` completion), its links and backlinks to follow. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Vault4NotePane(model: Vault4Model, index: Vault4Index, note: Vault4Note, wide: Boolean) {
    val i = model.selected ?: return
    val readLabel = stringResource(Res.string.d4_vault_read)
    val editLabel = stringResource(Res.string.d4_vault_edit)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!wide) {
            Button(stringResource(Res.string.d4_vault_all), onClick = { model.select(null) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(note.name, style = Theme[typography][heading], color = Theme[colors][textColor])
            if (note.folder.isNotEmpty()) Text(note.folder, style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegmentedControl(
                options = listOf(false, true),
                selected = model.editing,
                onSelect = { edit -> if (edit) model.startEditing() else model.stopEditing() },
                optionLabel = { if (it) editLabel else readLabel },
                enabled = !note.truncated,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (model.editing) {
                Button(stringResource(Res.string.d4_vault_save), onClick = { model.save() }, size = ButtonSize.Small, enabled = model.dirty, loading = model.saving)
            }
            Button(stringResource(Res.string.d4_vault_rename), onClick = {
                model.nameField.setTextAndPlaceCursorAtEnd(note.name)
                model.ask = Vault4Ask.Rename
            }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            Button(stringResource(Res.string.d4_vault_delete), onClick = { model.ask = Vault4Ask.Delete }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        }
        if (note.truncated) {
            Text(stringResource(Res.string.d4_vault_read_only), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        if (model.editing) {
            Vault4Completion(model, index)
            TextField(model.draft, singleLine = false, maxLines = 40, modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp))
        } else {
            // The note's own text as Markdown, its title line left out when it repeats the name above, and its
            // [[links]] as links that open the note they name here (or say nothing for one not in the vault).
            val preview = remember(note.text, note.name) {
                runCatching { vault4PreviewMarkdown(vault4WithoutTitle(note.text, note.name).take(200_000), ::vault4LinkHref) }.getOrDefault(note.text)
            }
            CompositionLocalProvider(
                LocalFileLinks provides { uri -> vault4LinkTarget(uri)?.let { index.resolve(it, from = i) }?.let(model::follow) },
            ) {
                Box(Modifier.fillMaxWidth()) { MarkdownText(preview) }
            }
        }
        Spacer(Modifier.height(4.dp))
        Vault4LinkChips(stringResource(Res.string.d4_vault_links), index.outgoing(i), index, model::follow, missing = index.unresolved[i].orEmpty())
        Vault4LinkChips(stringResource(Res.string.d4_vault_backlinks), index.backlinks(i), index, model::follow)
    }
}

/** While a `[[` is open before the cursor, the notes it may name, to finish the link with one tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Vault4Completion(model: Vault4Model, index: Vault4Index) {
    val text = model.draft.text.toString()
    val cursor = model.draft.selection.start.coerceIn(0, text.length)
    val typed = remember(text, cursor) { vault4OpenLink(text.substring(0, cursor)) } ?: return
    val options = remember(index, typed) { index.complete(typed) }
    if (options.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.d4_vault_complete), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { option ->
                Chip(option.name, selected = false, onClick = {
                    model.draft.edit { replace(cursor - typed.length, cursor, option.name + "]]") }
                })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Vault4LinkChips(title: String, notes: List<Int>, index: Vault4Index, onFollow: (Int) -> Unit, missing: List<String> = emptyList()) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = Theme[typography][label], color = Theme[colors][textSecondary])
        if (notes.isEmpty() && missing.isEmpty()) {
            Text(stringResource(Res.string.d4_vault_none), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                notes.forEach { n -> Chip(index.notes[n].name, selected = false, onClick = { onFollow(n) }) }
            }
            if (missing.isNotEmpty()) {
                Text(
                    stringResource(Res.string.d4_vault_missing, missing.take(12).joinToString(", ")),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                )
            }
        }
    }
}

/** The page's questions: reload or overwrite, delete, rename, a new note, dropping edits. */
@Composable
private fun Vault4Dialogs(model: Vault4Model) {
    val ask = model.ask
    val cancel = stringResource(Res.string.d4_vault_cancel)
    Dialog(
        visible = ask == Vault4Ask.Conflict,
        onDismissRequest = { model.ask = null },
        title = stringResource(Res.string.d4_vault_conflict_title),
        message = stringResource(Res.string.d4_vault_conflict_body),
        actions = {
            Button(cancel, onClick = { model.ask = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.d4_vault_reload), onClick = model::reload, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            Button(stringResource(Res.string.d4_vault_overwrite), onClick = { model.save(force = true) }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
    Dialog(
        visible = ask == Vault4Ask.Delete,
        onDismissRequest = { model.ask = null },
        title = stringResource(Res.string.d4_vault_delete_title),
        message = stringResource(Res.string.d4_vault_delete_body, model.note?.name.orEmpty()),
        actions = {
            Button(cancel, onClick = { model.ask = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.d4_vault_delete), onClick = model::delete, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
    Dialog(
        visible = ask == Vault4Ask.Rename || ask == Vault4Ask.New,
        onDismissRequest = { model.ask = null },
        title = stringResource(if (ask == Vault4Ask.New) Res.string.d4_vault_new_title else Res.string.d4_vault_rename_title),
        message = if (ask == Vault4Ask.Rename) stringResource(Res.string.d4_vault_rename_body) else null,
        actions = {
            Button(cancel, onClick = { model.ask = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(if (ask == Vault4Ask.New) Res.string.d4_vault_create else Res.string.d4_vault_rename),
                onClick = { if (ask == Vault4Ask.New) model.create() else model.rename() },
                enabled = model.nameField.text.isNotBlank(),
                size = ButtonSize.Small,
            )
        },
    ) {
        TextField(model.nameField, label = stringResource(Res.string.d4_vault_name), autofocus = true)
    }
    val discard = ask as? Vault4Ask.Discard
    Dialog(
        visible = discard != null,
        onDismissRequest = { model.ask = null },
        title = stringResource(Res.string.d4_vault_discard_title),
        message = stringResource(Res.string.d4_vault_discard_body),
        actions = {
            Button(stringResource(Res.string.d4_vault_keep), onClick = { model.ask = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.d4_vault_discard), onClick = { model.discardThen(discard?.then) }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
}

@Composable
private fun vault4NoticeText(notice: Vault4Notice): String = when (notice.kind) {
    Vault4Notice.Kind.Saved -> stringResource(Res.string.d4_vault_n_saved)
    Vault4Notice.Kind.SaveFailed -> stringResource(Res.string.d4_vault_n_save_failed, notice.detail)
    Vault4Notice.Kind.TooLarge -> stringResource(Res.string.d4_vault_n_too_large)
    Vault4Notice.Kind.Deleted -> stringResource(Res.string.d4_vault_n_deleted)
    Vault4Notice.Kind.DeleteFailed -> stringResource(Res.string.d4_vault_n_delete_failed, notice.detail)
    Vault4Notice.Kind.Renamed -> stringResource(Res.string.d4_vault_n_renamed, notice.count)
    Vault4Notice.Kind.RenameSkipped -> stringResource(Res.string.d4_vault_n_rename_skipped, notice.detail)
    Vault4Notice.Kind.RenameFailed -> stringResource(Res.string.d4_vault_n_rename_failed, notice.detail)
    Vault4Notice.Kind.Made -> stringResource(Res.string.d4_vault_n_made)
    Vault4Notice.Kind.Exists -> stringResource(Res.string.d4_vault_n_exists)
    Vault4Notice.Kind.BadName -> stringResource(Res.string.d4_vault_n_bad_name)
    Vault4Notice.Kind.MakeFailed -> stringResource(Res.string.d4_vault_n_make_failed, notice.detail)
}

/** [text] without a first line `# <name>`, which would repeat the note's name shown above it. */
internal fun vault4WithoutTitle(text: String, name: String): String {
    val first = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return text
    if (first.trim().removePrefix("#").trim() != name.trim() || !first.trimStart().startsWith("# ")) return text
    return text.substringAfter(first).trimStart('\n', '\r')
}
