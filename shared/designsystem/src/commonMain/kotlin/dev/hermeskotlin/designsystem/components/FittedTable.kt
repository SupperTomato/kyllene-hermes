package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Lucide
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow as Overflow
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.background as backgroundToken
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.fade
import dev.hermeskotlin.designsystem.strokeStrong
import dev.hermeskotlin.designsystem.typography
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownDimens
import com.mikepenz.markdown.compose.elements.MarkdownTableBasicText
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes.HEADER
import org.intellij.markdown.flavours.gfm.GFMElementTypes.ROW
import org.intellij.markdown.flavours.gfm.GFMTokenTypes.CELL
import org.intellij.markdown.flavours.gfm.GFMTokenTypes.TABLE_SEPARATOR

private val CELL_PADDING_X = 12.dp
private val CELL_PADDING_Y = 8.dp

/**
 * A Markdown table whose columns are as wide as their cells need, not all the same. The library gives
 * every column an equal share of a fixed width, so a column holding one emoji took as much room as one
 * holding a sentence, and the table ran off the side of a phone. Every cell shows all of its text on as
 * many lines as it needs. See [tableColumnWidths] for how the room is shared; a table that still doesn't
 * fit scrolls sideways.
 */
@Composable
internal fun FittedTable(content: String, node: ASTNode, style: TextStyle) {
    val rows = remember(node) {
        node.children.filter { it.type == HEADER || it.type == ROW }.map { row -> row.children.filter { it.type == CELL } }
    }
    if (rows.isEmpty()) return
    // An Arabic table reads its first column from the right, like the prose around it.
    val rtl = remember(node, content) { Bidi.prefersRightToLeft(node.getTextInNode(content).toString()) }
    val dimens = LocalMarkdownDimens.current
    val shape = RoundedCornerShape(dimens.tableCornerSize)
    val faint = LocalMarkdownColors.current.dividerColor.fainter()
    // Copy table: the rows as Markdown (and tab-separated text on a desktop), once the table is whole.
    val copies = remember(node, content) { tableCopies(rows, node, content) }
    // Sorting by a header's tap and the pinned first column (ReplyTableSort.kt): the view only, back to the reply's
    // own order whenever the reply changes.
    val options = LocalReplyTableOptions.current
    val streaming = LocalStreaming.current
    var sort by remember(node, content) { mutableStateOf<ReplyTableSortOrder?>(null) }
    val sortable = options.sortable && !streaming && rows.size >= 3
    val shown = remember(rows, node, content, sort) {
        val order = sort
        if (order == null || rows.size < 3) rows else {
            val texts = rows.drop(1).map { row -> row.map { ReplyTableText.cellSource(it.getTextInNode(content).toString()) } }
            runCatching { listOf(rows[0]) + ReplyTableSorting.order(texts, order).map { rows[it + 1] } }.getOrDefault(rows)
        }
    }
    val grid = remember { GridOffsets() }
    val sideways = rememberScrollState()
    // While the sorted column is scrolled out of sight, a chip beside Copy table says what the rows are sorted by.
    val currentSort = sort
    val sortedOutOfView by remember(grid, sideways, currentSort) { derivedStateOf { sortedColumnHidden(currentSort, grid, sideways.value) } }
    val sortedName = remember(rows, content, sort) {
        sort?.let { order -> rows[0].getOrNull(order.column)?.let { ReplyTableSorting.plain(ReplyTableText.cellSource(it.getTextInNode(content).toString())) } }
    }
    val edge = LocalMarkdownColors.current.dividerColor
    val night = Theme[colors][backgroundToken].luminance() < 0.5f
    Column(Modifier.fillMaxWidth()) {
    // Over the table's end, as a code block's Copy is: under it, it would cover a wide table's scrollbar.
    val order = sort
    val chip = if (order != null && sortedName != null && sortedOutOfView) sortedName else null
    if (!LocalStreaming.current) TableCopyRow(copies.first, copies.second) {
        if (chip != null && order != null) SortedByChip(chip, order.descending, options.words) { sort = null }
    }
    BoxWithConstraints(
        Modifier
            .background(LocalMarkdownColors.current.tableBackground, shape)
            .border(dimens.dividerThickness, faint, shape)
            .clip(shape),
    ) {
        val available = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Box { Column {
                Box {
                    // Fades where more columns wait to the side, so a cell cut at the edge reads as scrolling on.
                    // A pinned table settles with a column against the pinned edge, so no sliver of one shows beside it.
                    val snap = rememberSnapFlingBehavior(remember(grid, sideways) { ColumnSnap(grid, sideways) })
                    Box(Modifier.edgeFades(sideways, grid).horizontalScroll(sideways, flingBehavior = snap)) {
                        TableGrid(
                            shown, content, style, available, LocalMarkdownColors.current.dividerColor, dimens.dividerThickness,
                            grid = grid,
                            sort = sort,
                            onSort = if (sortable) { column -> sort = ReplyTableSortOrder.next(sort, column) } else null,
                            words = options.words,
                            // Pinned only left to right: a right-to-left table keeps scrolling whole.
                            pinned = if (options.pinFirstColumn && !rtl) sideways else null,
                        )
                    }
                }
                // A table wider than the reply shows the desktop's bar to drag it by, as a wide code block does, in a
                // band of its own under the last row so it never covers a cell (phones draw no bar: no band). It is in
                // the table's direction too, so for a right-to-left table it starts at the right and drags the same way.
                if (sideways.maxValue > 0) {
                    // Room above it from the last row; its place along the frame's bottom stays where the bar always was.
                    HorizontalScrollbar(sideways, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 2.dp))
                }
            }
                // The pinned column's edge, once something has gone under it: a hairline and a soft shade, down through
                // the scrollbar's band to the frame.
                Box(Modifier.matchParentSize().drawBehind { drawPinnedEdge(grid, sideways.value, edge, night) })
            }
        }
    }
    }
}

/** Whether the sorted column is (mostly) out of sight: less than half of it shows beside the pinned column. */
private fun sortedColumnHidden(sort: ReplyTableSortOrder?, grid: GridOffsets, scroll: Int): Boolean {
    val order = sort ?: return false
    val lefts = grid.columnLefts
    val column = order.column
    if (column !in lefts.indices || grid.viewport <= 0) return false
    if (grid.pinned && column == 0) return false
    val width = (if (column + 1 < lefts.size) lefts[column + 1] else grid.contentWidth) - lefts[column]
    if (width <= 0) return false
    val left = lefts[column] - scroll
    val from = if (grid.pinned) grid.pinWidth else 0
    val seen = minOf(left + width, grid.viewport) - maxOf(left, from)
    return seen < width / 2
}

/**
 * The table's content faded to nothing over [FADE] at a side with more columns past it: after the pinned column
 * (or the start) once scrolled, and at the end while there's more. A mask, so it works over glass too.
 */
private fun Modifier.edgeFades(sideways: ScrollState, grid: GridOffsets): Modifier = this
    .graphicsLayer { compositingStrategy = if (sideways.maxValue > 0) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        if (sideways.maxValue <= 0) return@drawWithContent
        val fade = FADE.toPx().coerceAtMost(size.width / 4)
        val rtl = layoutDirection == LayoutDirection.Rtl
        val startEdge = if (grid.pinned) grid.pinWidth.toFloat() else 0f
        // At the start, only the part of a column still showing past the edge fades: none once one rests against it.
        val startFade = minOf(fade, cutRemainder(grid, sideways.value + startEdge.toInt()).toFloat())
        if (sideways.value > 0 && startFade >= 1f) {
            val fade = startFade
            val from = if (rtl) size.width - startEdge - fade else startEdge
            val colors = if (rtl) listOf(Color.Black, Color.Transparent) else listOf(Color.Transparent, Color.Black)
            drawRect(Brush.horizontalGradient(colors, startX = from, endX = from + fade), Offset(from, 0f), Size(fade, size.height), blendMode = BlendMode.DstIn)
        }
        if (sideways.value < sideways.maxValue) {
            val from = if (rtl) 0f else size.width - fade
            // Not quite to nothing: a trace of the next column stays, so the edge reads as more to come.
            val colors = if (rtl) listOf(Color.Black.copy(alpha = 0.18f), Color.Black) else listOf(Color.Black, Color.Black.copy(alpha = 0.18f))
            drawRect(Brush.horizontalGradient(colors, startX = from, endX = from + fade), Offset(from, 0f), Size(fade, size.height), blendMode = BlendMode.DstIn)
        }
    }

private val FADE = 40.dp

/** How much of the column cut at [edge] (content offset) still shows past it; 0 when [edge] falls on a column's start. */
private fun cutRemainder(grid: GridOffsets, edge: Int): Int {
    val lefts = grid.columnLefts
    for (column in lefts.indices) {
        val end = if (column + 1 < lefts.size) lefts[column + 1] else grid.contentWidth
        if (edge <= lefts[column] + 1) return 0
        if (edge < end) return end - edge
    }
    return 0
}

/**
 * Where a pinned table's sideways scroll comes to rest: the nearest column start against the pinned edge (or either
 * end). A table that isn't pinned rests where the fling ends.
 */
private class ColumnSnap(private val grid: GridOffsets, private val state: ScrollState) : SnapLayoutInfoProvider {
    override fun calculateSnapOffset(velocity: Float): Float {
        val lefts = grid.columnLefts
        val current = state.value
        if (!grid.pinned || lefts.size < 2) return 0f
        var best = 0
        var bestDistance = current
        for (column in 1..lefts.size) {
            val point = if (column == lefts.size) state.maxValue else (lefts[column] - grid.pinWidth).coerceIn(0, state.maxValue)
            val distance = kotlin.math.abs(point - current)
            if (distance < bestDistance) {
                best = point
                bestDistance = distance
            }
        }
        return (best - current).toFloat()
    }
}

/** The pinned column's edge once columns have gone under it: a firm line, and a shade past it. */
private fun DrawScope.drawPinnedEdge(grid: GridOffsets, scroll: Int, line: Color, night: Boolean) {
    if (!grid.pinned || scroll <= 0) return
    val x = grid.pinWidth.toFloat()
    val thick = 1.dp.toPx()
    val shade = 14.dp.toPx()
    drawRect(
        Brush.horizontalGradient(listOf(Color.Black.copy(alpha = if (night) 0.42f else 0.16f), Color.Transparent), startX = x, endX = x + shade),
        Offset(x, 0f), Size(shade, size.height),
    )
    drawRect(line, Offset(x - thick, 0f), Size(thick, size.height))
}

/** "Sorted by <column>" beside Copy table while that column is out of sight; a tap gives the reply's order back. */
@Composable
private fun RowScope.SortedByChip(name: String, descending: Boolean, words: ReplyTableWords, onClear: () -> Unit) {
    val ink = Theme[colors][accentText]
    Row(
        Modifier
            .weight(1f, fill = false)
            .heightIn(min = 32.dp)
            .clip(CircleShape)
            .handCursor()
            .clickable(role = Role.Button, onClickLabel = words.clearSort, onClick = onClear)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.background(Theme[colors][accent].fade(0.16f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnstyledIcon(if (descending) Lucide.ArrowDown else Lucide.ArrowUp, contentDescription = null, tint = ink, modifier = Modifier.size(11.dp))
            Text(
                words.sortedBy.replace("%1\$s", name),
                style = Theme[typography][caption],
                color = ink,
                maxLines = 1,
                overflow = Overflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            UnstyledIcon(Lucide.X, contentDescription = null, tint = ink, modifier = Modifier.size(11.dp))
        }
    }
}

/** The table as Markdown (its alignments kept) and as tab-separated text, from its cells as written. */
private fun tableCopies(rows: List<List<ASTNode>>, node: ASTNode, content: String): Pair<String, String> {
    val cells = rows.map { row -> row.map { ReplyTableText.cellSource(it.getTextInNode(content).toString()) } }
    val separator = node.children.firstOrNull { it.type == TABLE_SEPARATOR }?.getTextInNode(content)?.toString().orEmpty()
    return ReplyTableText.markdown(cells, ReplyTableText.alignments(separator)) to ReplyTableText.tsv(cells)
}

@Composable
private fun TableGrid(
    rows: List<List<ASTNode>>,
    content: String,
    style: TextStyle,
    availableWidth: Int,
    dividerColor: Color,
    dividerThickness: Dp,
    sort: ReplyTableSortOrder? = null,
    onSort: ((Int) -> Unit)? = null,
    words: ReplyTableWords = ReplyTableWords(),
    /** The table's sideways scroll, when its first column stays in place as the rest scrolls; null: it scrolls too. */
    pinned: ScrollState? = null,
    grid: GridOffsets = remember { GridOffsets() },
) {
    val columnCount = rows.maxOf { it.size }
    val sortInk = Theme[colors][accentText]
    val sortWash = Theme[colors][accent].fade(0.14f)
    Layout(
        content = {
            rows.forEachIndexed { rowIndex, cells ->
                cells.forEachIndexed { columnIndex, cell ->
                    val header = rowIndex == 0
                    val sortedHere = header && sort?.column == columnIndex
                    Column(
                        Modifier
                            // A cell scrolled under the pinned column is cut exactly at its edge: no slivers beside it.
                            .then(if (pinned != null && columnIndex > 0) Modifier.underPinnedEdge(grid, pinned, columnIndex) else Modifier)
                            .then(if (sortedHere) Modifier.background(sortWash) else Modifier)
                            .then(if (header && onSort != null) Modifier.sortableHeader(columnIndex, cell, content, sortedHere, sort, words, onSort) else Modifier)
                            .padding(horizontal = CELL_PADDING_X, vertical = CELL_PADDING_Y)
                            // The row and column are enough for TalkBack; a heading per header cell would crowd
                            // out the reply's real headings when moving by heading.
                            .semantics { collectionItemInfo = CollectionItemInfo(rowIndex, 1, columnIndex, 1) },
                    ) {
                        if (sortedHere) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f, fill = false)) {
                                    MarkdownTableBasicText(content = content, cell = cell, style = style.copy(fontWeight = FontWeight.Bold, color = sortInk), maxLines = Int.MAX_VALUE, overflow = TextOverflow.Clip)
                                }
                                SortArrow(sort?.descending == true, sortInk)
                            }
                        } else {
                            MarkdownTableBasicText(
                                content = content,
                                cell = cell,
                                style = if (header) style.copy(fontWeight = FontWeight.Bold) else style,
                                maxLines = Int.MAX_VALUE,
                                overflow = TextOverflow.Clip,
                            )
                        }
                    }
                }
            }
        },
        modifier = Modifier
            .semantics { collectionInfo = CollectionInfo(rowCount = rows.size, columnCount = columnCount) }
            // Drawn rather than laid out as boxes: a box as tall as a table of thousands of lines asks for
            // Constraints Compose can't represent.
            .drawBehind { drawGrid(grid, dividerColor, dividerThickness.roundToPx().coerceAtLeast(1).toFloat(), pinnedEdge = if (grid.pinned && pinned != null) pinned.value + grid.pinWidth else null) },
    ) { measurables, _ ->
        val narrowest = IntArray(columnCount)
        val widest = IntArray(columnCount)
        var next = 0
        rows.forEach { cells ->
            for (column in cells.indices) {
                val cell = measurables[next++]
                narrowest[column] = maxOf(narrowest[column], cell.minIntrinsicWidth(Constraints.Infinity))
                widest[column] = maxOf(widest[column], cell.maxIntrinsicWidth(Constraints.Infinity))
            }
        }
        val fitted = tableColumnWidths(narrowest, widest, availableWidth)
        // The first column stays put only when the table is wider than its room and that column leaves room for
        // the rest (no more than 45% of it). A table that scrolls anyway then gives each column the width it wants
        // (up to 60% of the room), so short cells like `FX 210` stay on one line instead of breaking at each word.
        val cap = (availableWidth * 0.6f).toInt()
        val unwrapped = IntArray(columnCount) { maxOf(narrowest[it].coerceAtMost(availableWidth.coerceAtMost(MAX_COLUMN_WIDTH)), minOf(widest[it], cap)) }
        val pin = pinned != null && columnCount >= 2 && fitted.sum() > availableWidth && unwrapped[0] <= availableWidth * 0.45f
        val widths = if (pin) unwrapped else fitted

        next = 0
        val placeables = arrayOfNulls<Placeable>(measurables.size)
        val rowHeights = IntArray(rows.size)
        rows.forEachIndexed { rowIndex, cells ->
            for (column in cells.indices) {
                val index = next++
                val measurable = measurables[index]
                if (pin && column == 0) {
                    // Measured once its row's height is known, to fill it: its own background covers what scrolls under it.
                    rowHeights[rowIndex] = maxOf(rowHeights[rowIndex], measurable.minIntrinsicHeight(widths[0]))
                    continue
                }
                val placeable = measurable.measure(Constraints.fixedWidth(widths[column]))
                placeables[index] = placeable
                rowHeights[rowIndex] = maxOf(rowHeights[rowIndex], placeable.height)
            }
        }
        if (pin) {
            next = 0
            rows.forEachIndexed { rowIndex, cells ->
                for (column in cells.indices) {
                    val index = next++
                    if (column == 0) placeables[index] = measurables[index].measure(Constraints.fixed(widths[0], rowHeights[rowIndex]))
                }
            }
        }
        val rowTops = tableOffsets(rowHeights)
        val columnLefts = tableOffsets(widths)
        grid.rowTops = rowTops
        grid.columnLefts = columnLefts
        grid.pinned = pin
        grid.pinWidth = widths[0]
        grid.contentWidth = widths.sum()
        grid.viewport = availableWidth

        layout(widths.sum(), rowHeights.sum()) {
            var index = 0
            val firsts = ArrayList<Pair<Placeable, Int>>()
            rows.forEachIndexed { rowIndex, cells ->
                for (column in cells.indices) {
                    val placeable = placeables[index++] ?: continue
                    if (pin && column == 0) firsts += placeable to rowTops[rowIndex] else placeable.placeRelative(columnLefts[column], rowTops[rowIndex])
                }
            }
            // Last, so they're drawn over the cells scrolling under them; shifted by the scroll, so they stay.
            val shift = if (pin) pinned!!.value else 0
            for ((placeable, top) in firsts) placeable.placeRelative(shift, top, zIndex = 1f)
        }
    }
}

/** Where the last layout put each row and column, for drawing the grid behind the cells and the pinned edge. */
private class GridOffsets {
    var rowTops by mutableStateOf(IntArray(0))
    var columnLefts by mutableStateOf(IntArray(0))
    var pinned by mutableStateOf(false)
    var pinWidth by mutableStateOf(0)
    var contentWidth by mutableStateOf(0)
    var viewport by mutableStateOf(0)
}

/** Draws a cell only right of the pinned column's edge (left to right only, which is where a column is pinned). */
private fun Modifier.underPinnedEdge(grid: GridOffsets, sideways: ScrollState, column: Int): Modifier = drawWithContent {
    val lefts = grid.columnLefts
    if (!grid.pinned || column !in lefts.indices) return@drawWithContent drawContent()
    val cut = sideways.value + grid.pinWidth - lefts[column].toFloat()
    when {
        cut <= 0f -> drawContent()
        cut >= size.width -> Unit
        else -> clipRect(left = cut) { this@drawWithContent.drawContent() }
    }
}

/** A header cell that sorts its column on a tap, saying so to TalkBack. */
private fun Modifier.sortableHeader(
    column: Int,
    cell: ASTNode,
    content: String,
    sortedHere: Boolean,
    sort: ReplyTableSortOrder?,
    words: ReplyTableWords,
    onSort: (Int) -> Unit,
): Modifier {
    val name = ReplyTableSorting.plain(ReplyTableText.cellSource(cell.getTextInNode(content).toString()))
    val label = words.sortBy.replace("%1\$s", name)
    return this
        .handCursor()
        .clickable(role = Role.Button, onClickLabel = label) { onSort(column) }
        .semantics {
            if (sortedHere) stateDescription = if (sort?.descending == true) words.descending else words.ascending
        }
}

@Composable
private fun SortArrow(descending: Boolean, tint: Color) {
    UnstyledIcon(
        if (descending) Lucide.ArrowDown else Lucide.ArrowUp,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.padding(start = 4.dp).size(14.dp),
    )
}

/**
 * A faint tint behind every second body row, so a long row can be followed across, then the lines between
 * rows (the one under the header a little stronger) and between columns.
 */
private fun DrawScope.drawGrid(grid: GridOffsets, dividerColor: Color, line: Float, pinnedEdge: Int? = null) {
    val rowTops = grid.rowTops
    val columnLefts = grid.columnLefts
    val bottomOf = { row: Int -> if (row + 1 < rowTops.size) rowTops[row + 1].toFloat() else size.height }
    for (row in 2 until rowTops.size step 2) {
        drawRect(dividerColor.fainter(0.3f), Offset(0f, rowTops[row].toFloat()), Size(size.width, bottomOf(row) - rowTops[row]))
    }
    for (row in 1 until rowTops.size) {
        val color = if (row == 1) dividerColor else dividerColor.fainter()
        drawRect(color, Offset(0f, rowTops[row] - line), Size(size.width, line))
    }
    for (column in 1 until columnLefts.size) {
        val start = columnLefts[column] - line
        // A line scrolled under the pinned column would show through it.
        if (pinnedEdge != null && start < pinnedEdge - line) continue
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - start - line else start
        drawRect(dividerColor.fainter(), Offset(x, 0f), Size(line, size.height))
    }
}

/** The same colour, fainter: the grid between cells should read as a hint, not as a frame. */
private fun Color.fainter(strength: Float = 0.55f): Color = copy(alpha = alpha * strength)
