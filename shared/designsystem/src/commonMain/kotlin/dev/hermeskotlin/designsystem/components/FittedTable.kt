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
import dev.hermeskotlin.designsystem.background as backgroundToken
import dev.hermeskotlin.designsystem.colors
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
    val pinBase = Theme[colors][backgroundToken]
    Column(Modifier.fillMaxWidth()) {
    // Over the table's end, as a code block's Copy is: under it, it would cover a wide table's scrollbar.
    if (!LocalStreaming.current) TableCopyRow(copies.first, copies.second)
    BoxWithConstraints(
        Modifier
            .background(LocalMarkdownColors.current.tableBackground, shape)
            .border(dimens.dividerThickness, faint, shape)
            .clip(shape),
    ) {
        val available = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val sideways = rememberScrollState()
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Box(Modifier.horizontalScroll(sideways)) {
                TableGrid(
                    shown, content, style, available, LocalMarkdownColors.current.dividerColor, dimens.dividerThickness,
                    sort = sort,
                    onSort = if (sortable) { column -> sort = ReplyTableSortOrder.next(sort, column) } else null,
                    words = options.words,
                    // Pinned only left to right: a right-to-left table keeps scrolling whole.
                    pinned = if (options.pinFirstColumn && !rtl) sideways else null,
                    pinColors = listOf(pinBase, LocalMarkdownColors.current.tableBackground),
                )
            }
            // A table wider than the reply shows the desktop's bar to drag it by, as a wide code block does. It is in
            // the table's direction too, so for a right-to-left table it starts at the right and drags the same way.
            Box(Modifier.matchParentSize()) { HorizontalScrollbar(sideways, Modifier.align(Alignment.BottomStart).fillMaxWidth()) }
        }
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
    /** What a pinned cell is painted with, bottom first, so the cells scrolling under it don't show through. */
    pinColors: List<Color> = emptyList(),
) {
    val columnCount = rows.maxOf { it.size }
    val grid = remember { GridOffsets() }
    val lastRow = rows.lastIndex
    Layout(
        content = {
            rows.forEachIndexed { rowIndex, cells ->
                cells.forEachIndexed { columnIndex, cell ->
                    val header = rowIndex == 0
                    val sortedHere = header && sort?.column == columnIndex
                    Column(
                        Modifier
                            .then(if (pinned != null && columnIndex == 0) Modifier.drawBehind { drawPinnedCell(grid, rowIndex, lastRow, pinColors, dividerColor, dividerThickness.toPx().coerceAtLeast(1f), scrolled = pinned.value > 0) } else Modifier)
                            .then(if (header && onSort != null) Modifier.sortableHeader(columnIndex, cell, content, sortedHere, sort, words, onSort) else Modifier)
                            .padding(horizontal = CELL_PADDING_X, vertical = CELL_PADDING_Y)
                            // The row and column are enough for TalkBack; a heading per header cell would crowd
                            // out the reply's real headings when moving by heading.
                            .semantics { collectionItemInfo = CollectionItemInfo(rowIndex, 1, columnIndex, 1) },
                    ) {
                        if (sortedHere) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f, fill = false)) {
                                    MarkdownTableBasicText(content = content, cell = cell, style = style.copy(fontWeight = FontWeight.Bold), maxLines = Int.MAX_VALUE, overflow = TextOverflow.Clip)
                                }
                                SortArrow(sort?.descending == true, style.color)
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
            .drawBehind { drawGrid(grid, dividerColor, dividerThickness.roundToPx().coerceAtLeast(1).toFloat()) },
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

/** Where the last layout put each row and column, for drawing the grid behind the cells. */
private class GridOffsets {
    var rowTops by mutableStateOf(IntArray(0))
    var columnLefts by mutableStateOf(IntArray(0))
    var pinned by mutableStateOf(false)
}

/** A pinned cell's own ground, the row stripe and line under it, and the edge the rest scrolls under. */
private fun DrawScope.drawPinnedCell(grid: GridOffsets, rowIndex: Int, lastRow: Int, colors: List<Color>, dividerColor: Color, line: Float, scrolled: Boolean) {
    if (!grid.pinned) return
    colors.forEach { drawRect(it) }
    if (rowIndex >= 2 && rowIndex % 2 == 0) drawRect(dividerColor.fainter(0.3f))
    if (rowIndex < lastRow) {
        drawRect(if (rowIndex == 0) dividerColor else dividerColor.fainter(), Offset(0f, size.height - line), Size(size.width, line))
    }
    drawRect(dividerColor, Offset(size.width - line, 0f), Size(line, size.height))
    // Once the rest has scrolled under it, a soft shade past its edge shows what goes under.
    if (scrolled) {
        val shade = 6.dp.toPx()
        drawRect(
            Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.16f), Color.Transparent), startX = size.width, endX = size.width + shade),
            Offset(size.width, 0f), Size(shade, size.height),
        )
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
        modifier = Modifier.padding(start = 4.dp).size(12.dp),
    )
}

/**
 * A faint tint behind every second body row, so a long row can be followed across, then the lines between
 * rows (the one under the header a little stronger) and between columns.
 */
private fun DrawScope.drawGrid(grid: GridOffsets, dividerColor: Color, line: Float) {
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
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - start - line else start
        drawRect(dividerColor.fainter(), Offset(x, 0f), Size(line, size.height))
    }
}

/** The same colour, fainter: the grid between cells should read as a hint, not as a frame. */
private fun Color.fainter(strength: Float = 0.55f): Color = copy(alpha = alpha * strength)
