package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Binary
import com.composables.icons.lucide.Building2
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Film
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Video
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.X
import com.composeunstyled.AnchorAlignment
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.Catalogue
import dev.hermeskotlin.core.magpie.CatalogueCap
import dev.hermeskotlin.core.magpie.CatalogueExtraReply
import dev.hermeskotlin.core.magpie.CatalogueFilter
import dev.hermeskotlin.core.magpie.CatalogueKindId
import dev.hermeskotlin.core.magpie.CatalogueMetaReply
import dev.hermeskotlin.core.magpie.CatalogueModel
import dev.hermeskotlin.core.magpie.CatalogueReply
import dev.hermeskotlin.core.magpie.CatalogueSort
import dev.hermeskotlin.core.magpie.CatalogueUse
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The catalogue as the tab reads it: Hermes's own model, and every chat model Magpie offers. */
internal data class MagpieCatalogueData(val hermesModel: String, val models: List<CatalogueModel>)

/** How the catalogue shows its models: cards, or a compact list. */
internal enum class MagpieCatalogueLayout { Cards, List }

/** The Catalogue tab: every chat model Magpie offers, to search, filter, sort and compare, and the models beyond chat. */
@Composable
internal fun MagpieCatalogueTab() {
    val catalog = rememberMagpie("catalog") { json ->
        json.decodeMagpie<CatalogueReply>().let { MagpieCatalogueData(it.hermesModel, it.models()) }
    }
    val meta = rememberMagpie("catalog-meta") { it.decodeMagpie<CatalogueMetaReply>() }
    val extra = rememberMagpie("catalog-extra") { it.decodeMagpie<CatalogueExtraReply>() }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    MagpieLoaded(catalog) { data ->
        MagpieCatalogueView(
            data,
            meta = meta.value ?: CatalogueMetaReply(),
            extra = extra,
            notes = catalog.notes,
            metaNotes = meta.notes,
            onCopy = { id -> scope.launch { clipboard.setClipEntry(plainTextClipEntry(id)) } },
        )
    }
}

/** The Catalogue drawn from decoded replies; [extra] may still be loading or have failed. */
@Composable
internal fun MagpieCatalogueView(
    data: MagpieCatalogueData,
    meta: CatalogueMetaReply = CatalogueMetaReply(),
    extra: MagpieLoad<CatalogueExtraReply> = MagpieLoad(),
    notes: List<String> = emptyList(),
    metaNotes: List<String> = emptyList(),
    onCopy: (String) -> Unit = {},
    initialCompare: List<String> = emptyList(),
    initialLayout: MagpieCatalogueLayout = MagpieCatalogueLayout.Cards,
    initialKind: CatalogueKindId? = null,
) {
    val models = data.models
    val search = remember { TextFieldState() }
    var owner by remember { mutableStateOf<String?>(null) }
    var caps by remember { mutableStateOf(emptySet<CatalogueCap>()) }
    var pricedOnly by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(CatalogueSort.Name) }
    var layout by remember { mutableStateOf(initialLayout) }
    var shown by remember { mutableStateOf(0) }
    var compare by remember { mutableStateOf(initialCompare) }
    var detail by remember { mutableStateOf<String?>(null) }
    val filter = CatalogueFilter(search.text.toString(), owner, caps, pricedOnly)
    val list = remember(models, filter, sort, meta) { Catalogue.list(models, filter, sort, meta) }
    val owners = remember(models) { Catalogue.owners(models) }
    val useful = remember(models) { Catalogue.usefulCaps(models) }
    val max = remember(list) { Catalogue.maxPrices(list) }
    val page = if (layout == MagpieCatalogueLayout.List) 60 else 24
    val limit = maxOf(shown, page)
    val compared = compare.mapNotNull { id -> models.firstOrNull { it.id == id } }
    val toggle = { id: String -> compare = Catalogue.toggle(compare, id) }
    val extraCount = extra.value?.distinct ?: 0

    MagpieTabScroll {
        MagpieNotes(notes)
        Text(
            listOfNotNull(
                stringResource(Res.string.magpie_catalogue_summary, magpieCount(models.size), owners.size),
                extraCount.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_catalogue_summary_more, magpieCount(it)) },
            ).joinToString(" · "),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
        )
        TextField(search, Modifier.fillMaxWidth(), placeholder = stringResource(Res.string.magpie_catalogue_search), leadingIcon = Lucide.Search, clearable = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            CatalogueOwnerMenu(owners, models.size, owner) { owner = it; shown = 0 }
            CatalogueSortMenu(sort) { sort = it }
            MagpieChoices(
                MagpieCatalogueLayout.entries,
                layout,
                { layout = it; shown = 0 },
                { stringResource(if (it == MagpieCatalogueLayout.Cards) Res.string.magpie_catalogue_cards else Res.string.magpie_catalogue_list) },
            )
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            useful.forEach { cap ->
                CatalogueToggleChip(catalogueCapLabel(cap), catalogueCapIcon(cap), cap in caps, count = models.count(cap.test)) {
                    caps = if (cap in caps) caps - cap else caps + cap
                    shown = 0
                }
            }
            CatalogueToggleChip(stringResource(Res.string.magpie_catalogue_priced), null, pricedOnly) { pricedOnly = !pricedOnly; shown = 0 }
            if (filter.active) {
                Text(
                    stringResource(Res.string.magpie_catalogue_clear_filters),
                    style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][accent],
                    modifier = Modifier.clickable {
                        caps = emptySet(); owner = null; pricedOnly = false; search.clearText(); shown = 0
                    }.padding(horizontal = 6.dp, vertical = 6.dp),
                )
            }
        }
        if (compared.isNotEmpty()) {
            CatalogueCompare(compared, meta, onRemove = toggle, onClear = { compare = emptyList() })
        }
        if (list.isEmpty()) {
            MagpieCard { MagpieEmpty(stringResource(Res.string.magpie_catalogue_no_match)) }
        } else if (layout == MagpieCatalogueLayout.Cards) {
            CatalogueGrid(list.take(limit), minWidth = 260.dp, maxColumns = 4) { m, modifier ->
                CatalogueCard(
                    m, meta.of(m.id), max, useful,
                    hermes = m.id == data.hermesModel,
                    inCompare = m.id in compare,
                    canAdd = compare.size < Catalogue.MAX_COMPARE,
                    onCompare = { toggle(m.id) },
                    onCopy = { onCopy(m.id) },
                    onOpen = { detail = m.id },
                    modifier = modifier,
                )
            }
        } else {
            MagpieCard(padding = 6.dp) {
                list.take(limit).forEachIndexed { i, m ->
                    if (i > 0) MagpieDivider()
                    CatalogueListRow(m, meta.of(m.id), m.id == data.hermesModel, m.id in compare) { detail = m.id }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.magpie_catalogue_showing, magpieCount(minOf(limit, list.size)), magpieCount(list.size)),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                modifier = Modifier.weight(1f),
            )
            if (list.size > limit) {
                Text(
                    stringResource(Res.string.magpie_catalogue_show_more, minOf(page, list.size - limit)),
                    style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][accent],
                    modifier = Modifier.clickable { shown = limit + page }.padding(6.dp),
                )
            }
        }
        if (compare.isNotEmpty()) {
            Text(
                if (compare.size < Catalogue.MAX_COMPARE) stringResource(Res.string.magpie_catalogue_compare_room, Catalogue.MAX_COMPARE - compare.size)
                else stringResource(Res.string.magpie_catalogue_compare_full),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
        if (metaNotes.isNotEmpty()) {
            MagpieNotice(stringResource(Res.string.magpie_catalogue_meta_notes, metaNotes.joinToString(" · ")), MagpieTone.Neutral)
        }
        CatalogueBeyond(extra, onCopy, initialKind)
        Text(stringResource(Res.string.magpie_catalogue_price_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }

    val open = detail?.let { id -> models.firstOrNull { it.id == id } }
    if (open != null) {
        CatalogueDetailSheet(
            open, meta.of(open.id),
            hermes = open.id == data.hermesModel,
            inCompare = open.id in compare,
            canAdd = compare.size < Catalogue.MAX_COMPARE,
            onCompare = { toggle(open.id) },
            onCopy = { onCopy(open.id) },
            onDismiss = { detail = null },
        )
    }
}

@Composable
private fun catalogueCapLabel(cap: CatalogueCap): String = stringResource(
    when (cap) {
        CatalogueCap.Vision -> Res.string.magpie_catalogue_cap_vision
        CatalogueCap.Tools -> Res.string.magpie_catalogue_cap_tools
        CatalogueCap.Reasoning -> Res.string.magpie_catalogue_cap_reasoning
        CatalogueCap.Pdf -> Res.string.magpie_catalogue_cap_pdf
        CatalogueCap.Audio -> Res.string.magpie_catalogue_cap_audio
        CatalogueCap.Video -> Res.string.magpie_catalogue_cap_video
    },
)

private fun catalogueCapIcon(cap: CatalogueCap): ImageVector = when (cap) {
    CatalogueCap.Vision -> Lucide.Eye
    CatalogueCap.Tools -> Lucide.Wrench
    CatalogueCap.Reasoning -> Lucide.Lightbulb
    CatalogueCap.Pdf -> Lucide.FileText
    CatalogueCap.Audio -> Lucide.Volume2
    CatalogueCap.Video -> Lucide.Video
}

@Composable
private fun catalogueSortLabel(sort: CatalogueSort): String = stringResource(
    when (sort) {
        CatalogueSort.Name -> Res.string.magpie_catalogue_sort_name
        CatalogueSort.Provider -> Res.string.magpie_catalogue_sort_provider
        CatalogueSort.Context -> Res.string.magpie_catalogue_sort_context
        CatalogueSort.Input -> Res.string.magpie_catalogue_sort_input
        CatalogueSort.Output -> Res.string.magpie_catalogue_sort_output
        CatalogueSort.Popular -> Res.string.magpie_catalogue_sort_popular
        CatalogueSort.Speed -> Res.string.magpie_catalogue_sort_speed
    },
)

/** A per-1M price: "—" for none, "free", "$3", "$0.15". */
@Composable
private fun cataloguePrice(v: Double?): String = when {
    v == null -> "—"
    v == 0.0 -> stringResource(Res.string.magpie_catalogue_free)
    v >= 100 -> "$" + magpieFixed(v, 0)
    v >= 1 -> "$" + magpieFixed(v, 2).trimEnd('0').trimEnd('.')
    else -> "$" + magpieFixed(v, 3).trimEnd('0').trimEnd('.')
}

private fun catalogueTokens(n: Long?): String = n?.let { magpieCount(it) } ?: "—"

@Composable
private fun catalogueSpeed(tps: Double?): String = tps?.takeIf { it.isFinite() }?.let { stringResource(Res.string.magpie_catalogue_tps, magpieFixed(it, 0)) } ?: "—"

/** A chip-styled button that opens a menu. */
@Composable
private fun CatalogueMenuChip(label: String, icon: ImageVector, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.border(1.dp, Theme[colors][stroke], shape).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp))
        Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
        UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
    }
}

@Composable
private fun CatalogueOwnerMenu(owners: List<Pair<String, Int>>, total: Int, owner: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val all = stringResource(Res.string.magpie_catalogue_all_providers)
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        alignment = AnchorAlignment.Start,
        maxHeight = 380.dp,
        items = {
            MenuChoice(all, Lucide.Building2, selected = owner == null, onClick = { onPick(null) }, count = total)
            owners.forEach { (name, n) -> MenuChoice(name, Lucide.Building2, selected = owner == name, onClick = { onPick(name) }, count = n) }
        },
    ) {
        CatalogueMenuChip(owner ?: all, Lucide.Building2) { open = true }
    }
}

@Composable
private fun CatalogueSortMenu(sort: CatalogueSort, onPick: (CatalogueSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        alignment = AnchorAlignment.Start,
        items = { CatalogueSort.entries.forEach { s -> MenuChoice(catalogueSortLabel(s), Lucide.ArrowUpDown, selected = s == sort, onClick = { onPick(s) }) } },
    ) {
        CatalogueMenuChip(stringResource(Res.string.magpie_catalogue_sort, catalogueSortLabel(sort)), Lucide.ArrowUpDown) { open = true }
    }
}

/** A filter chip that's on or off, with an optional count. */
@Composable
private fun CatalogueToggleChip(label: String, icon: ImageVector?, on: Boolean, count: Int? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .alpha(if (enabled) 1f else 0.45f)
            .background(if (on) Theme[colors][accentSoft] else Color.Transparent, shape)
            .border(1.dp, if (on) Color.Transparent else Theme[colors][stroke], shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) UnstyledIcon(icon, contentDescription = null, tint = if (on) Theme[colors][accent] else Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
        Text(
            label,
            style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
            color = if (on) Theme[colors][text] else Theme[colors][textSecondary],
            maxLines = 1,
        )
        if (count != null) Text(magpieCount(count), style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][textTertiary], maxLines = 1)
    }
}

/** [items] in rows of as many as fit at [minWidth], up to [maxColumns]. */
@Composable
private fun <T> CatalogueGrid(items: List<T>, minWidth: Dp, maxColumns: Int, item: @Composable (T, Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / minWidth).toInt().coerceIn(1, maxColumns)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.chunked(columns).forEach { row ->
                CatalogueEqualRow(columns, 10.dp, row.size) { i, modifier -> item(row[i], modifier) }
            }
        }
    }
}

/** A price bar on a log scale, in [color], as long as [fraction]. */
@Composable
private fun CatalogueBar(fraction: Double, color: Color, modifier: Modifier = Modifier) {
    val track = Theme[colors][well]
    Canvas(modifier.height(5.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        if (fraction > 0) {
            drawRoundRect(color, size = Size((size.width * fraction.toFloat()).coerceAtLeast(size.height), size.height), cornerRadius = radius)
        }
    }
}

/** The input and output prices with their bars, or that Magpie has no price. */
@Composable
private fun CataloguePrices(m: CatalogueModel, max: Pair<Double, Double>) {
    if (m.priceIn == null && m.priceOut == null) {
        Text(stringResource(Res.string.magpie_catalogue_no_price), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        return
    }
    val rows = listOf(
        Triple(stringResource(Res.string.magpie_catalogue_in), m.priceIn, max.first) to magpieSeriesColor(0),
        Triple(stringResource(Res.string.magpie_catalogue_out), m.priceOut, max.second) to magpieSeriesColor(4),
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach { (row, color) ->
            val (label, value, top) = row
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.width(28.dp), maxLines = 1)
                CatalogueBar(Catalogue.priceFraction(value, top), color, Modifier.weight(1f))
                Text(
                    cataloguePrice(value),
                    style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
                    color = when (value) {
                        null -> Theme[colors][textTertiary]
                        0.0 -> Theme[colors][success]
                        else -> Theme[colors][text]
                    },
                    modifier = Modifier.widthIn(min = 52.dp),
                    maxLines = 1,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
    }
}

/** Who uses the model: its provider, Hermes's own model or Hermes's requests, a voice kind. */
@Composable
private fun CatalogueTags(m: CatalogueModel, use: CatalogueUse, hermes: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MagpiePill(m.owner)
        if (hermes) MagpiePill(stringResource(Res.string.magpie_catalogue_hermes_model), MagpieTone.Accent)
        else if (use.hermes > 0) MagpiePill(stringResource(Res.string.magpie_catalogue_hermes_uses, magpieCount(use.hermes)), MagpieTone.Good)
        if (m.voice.isNotBlank()) MagpiePill(m.voice)
    }
}

/** One model as a card: name, id, tags, size, capabilities, prices, use and speed, Compare. */
@Composable
private fun CatalogueCard(
    m: CatalogueModel,
    use: CatalogueUse,
    max: Pair<Double, Double>,
    useful: List<CatalogueCap>,
    hermes: Boolean,
    inCompare: Boolean,
    canAdd: Boolean,
    onCompare: () -> Unit,
    onCopy: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    val ring = if (inCompare) Theme[colors][accent] else Theme[colors][stroke]
    Column(
        modifier
            .glass(shape)
            .border(if (inCompare) 2.dp else 1.dp, ring, shape)
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
        // What the model is on top, its use and Compare at the foot, level across a row of cards.
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(m.name, style = Theme[typography][bodySmall].copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                    Text(m.id, style = Theme[typography][code].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                CatalogueIconAction(Lucide.Copy, stringResource(Res.string.magpie_catalogue_copy_id), onCopy)
            }
            Column(Modifier.padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CatalogueTags(m, use, hermes)
                val specs = listOfNotNull(
                    m.context?.let { stringResource(Res.string.magpie_catalogue_context, magpieCount(it)) },
                    m.maxOutput?.let { stringResource(Res.string.magpie_catalogue_max_out, magpieCount(it)) },
                )
                if (specs.isNotEmpty()) Text(specs.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textSecondary])
                val mine = m.caps.filter { it in useful }
                if (mine.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        mine.forEach { cap ->
                            val words = if (cap == CatalogueCap.Reasoning && m.levels.size > 1) stringResource(Res.string.magpie_catalogue_levels, catalogueCapLabel(cap), m.levels.size) else catalogueCapLabel(cap)
                            CatalogueCapPill(catalogueCapIcon(cap), words)
                        }
                    }
                }
                CataloguePrices(m, max)
            }
        }
        Column(Modifier.padding(top = 8.dp, end = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MagpieDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val parts = listOfNotNull(
                        if (use.calls > 0) stringResource(Res.string.magpie_catalogue_requests_at, magpieCount(use.calls)) + if (use.across) "*" else ""
                        else stringResource(Res.string.magpie_catalogue_not_used),
                        use.tps?.let { catalogueSpeed(it) },
                        use.ttftMs?.let { stringResource(Res.string.magpie_catalogue_first_token_short, magpieDuration(it)) },
                    )
                    parts.forEach { Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1) }
                }
                CatalogueToggleChip(
                    stringResource(Res.string.magpie_catalogue_compare),
                    if (inCompare) Lucide.Check else Lucide.Plus,
                    inCompare,
                    enabled = inCompare || canAdd,
                ) { onCompare() }
            }
        }
    }
}


@Composable
private fun CatalogueCapPill(icon: ImageVector, words: String) {
    Row(
        Modifier.background(Theme[colors][surface2], CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(11.dp))
        Text(words, style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = Theme[colors][textSecondary], maxLines = 1)
    }
}

@Composable
private fun CatalogueIconAction(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(32.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        UnstyledIcon(icon, contentDescription = description, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
    }
}

/** One model as a compact row: name and id, provider and size; prices and use on the right. */
@Composable
private fun CatalogueListRow(m: CatalogueModel, use: CatalogueUse, hermes: Boolean, inCompare: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(m.name, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (hermes) MagpiePill(stringResource(Res.string.magpie_catalogue_hermes_model), MagpieTone.Accent)
                if (inCompare) UnstyledIcon(Lucide.GitCompare, contentDescription = stringResource(Res.string.magpie_catalogue_compare), tint = Theme[colors][accent], modifier = Modifier.size(12.dp))
            }
            Text(
                listOfNotNull(m.owner, m.context?.let { magpieCount(it) }).joinToString(" · ") + "  " + m.id,
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (m.caps.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 2.dp)) {
                    m.caps.forEach { UnstyledIcon(catalogueCapIcon(it), contentDescription = catalogueCapLabel(it), tint = Theme[colors][textTertiary], modifier = Modifier.size(12.dp)) }
                }
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                if (m.priceIn == null && m.priceOut == null) "—" else "${cataloguePrice(m.priceIn)} / ${cataloguePrice(m.priceOut)}",
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][text],
                maxLines = 1,
            )
            Text(if (use.calls > 0) magpieCount(use.calls) + if (use.across) "*" else "" else "—", style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
        }
    }
}

/** A comparison row: its label, each model's value, which is best (lowest or highest), and an optional bar colour. */
private class CatalogueCompareRow(
    val label: String,
    val values: List<String>,
    val numbers: List<Double?> = emptyList(),
    val lowest: Boolean? = null,
    val bar: Color? = null,
)

/** Up to three models side by side, the best value in each row in green. */
@Composable
private fun CatalogueCompare(models: List<CatalogueModel>, meta: CatalogueMetaReply, onRemove: (String) -> Unit, onClear: () -> Unit) {
    val uses = models.map { meta.of(it.id) }
    val textOnly = stringResource(Res.string.magpie_catalogue_text_only)
    val yes = stringResource(Res.string.magpie_catalogue_yes)
    val no = stringResource(Res.string.magpie_catalogue_no)
    val notUsed = stringResource(Res.string.magpie_catalogue_not_used_short)
    val rows = listOf(
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_provider), models.map { it.owner }),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_context), models.map { catalogueTokens(it.context) }, models.map { it.context?.toDouble() }, lowest = false),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_max_out), models.map { catalogueTokens(it.maxOutput) }, models.map { it.maxOutput?.toDouble() }, lowest = false),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_input), models.map { cataloguePrice(it.priceIn) }, models.map { it.priceIn }, lowest = true, bar = magpieSeriesColor(0)),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_output), models.map { cataloguePrice(it.priceOut) }, models.map { it.priceOut }, lowest = true, bar = magpieSeriesColor(4)),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_cache), models.map { cataloguePrice(it.priceCacheRead) }, models.map { it.priceCacheRead }, lowest = true),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_reasoning), models.map { if (it.reasoning) it.levels.joinToString(" · ").ifBlank { yes } else no }),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_can), models.map { m -> m.caps.map { catalogueCapLabel(it) }.joinToString(" · ").ifBlank { textOnly } }),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_speed), uses.map { catalogueSpeed(it.tps) }, uses.map { it.tps }, lowest = false),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_first_token), uses.map { u -> u.ttftMs?.let { magpieDuration(it) } ?: "—" }, uses.map { it.ttftMs }, lowest = true),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_used), uses.map { if (it.calls > 0) magpieCount(it.calls) else "—" }),
        CatalogueCompareRow(stringResource(Res.string.magpie_catalogue_row_hermes), uses.map { if (it.hermes > 0) magpieCount(it.hermes) else notUsed }),
    )
    MagpieCard(
        title = stringResource(Res.string.magpie_catalogue_compare_title, models.size, Catalogue.MAX_COMPARE),
        subtitle = stringResource(Res.string.magpie_catalogue_compare_hint),
        trailing = {
            Text(
                stringResource(Res.string.magpie_catalogue_clear),
                style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][accent],
                modifier = Modifier.clickable(onClick = onClear).padding(4.dp),
            )
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // A phone puts each row's label over its values, so the values get the full width.
            val stacked = maxWidth < 560.dp
            Column {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!stacked) Spacer(Modifier.width(140.dp))
                    models.forEach { m ->
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(m.name, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 3, overflow = TextOverflow.Ellipsis)
                                if (m.name != m.id) Text(m.id, style = Theme[typography][code].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(Modifier.size(28.dp).clickable { onRemove(m.id) }, contentAlignment = Alignment.Center) {
                                UnstyledIcon(Lucide.X, contentDescription = stringResource(Res.string.magpie_catalogue_remove, m.name), tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp))
                            }
                        }
                    }
                    // An empty slot keeps the columns as wide as with three.
                    repeat(Catalogue.MAX_COMPARE - models.size) { Spacer(Modifier.weight(1f)) }
                }
                rows.forEach { row ->
                    MagpieDivider()
                    val best = row.lowest?.let { Catalogue.best(row.numbers, it) }
                    val top = row.numbers.filterNotNull().maxOrNull()?.coerceAtLeast(1e-9) ?: 1e-9
                    val label = @Composable { modifier: Modifier ->
                        Text(row.label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary], modifier = modifier)
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (stacked) label(Modifier)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (!stacked) label(Modifier.width(140.dp).padding(top = 2.dp))
                            row.values.forEachIndexed { i, value ->
                                val isBest = best != null && row.numbers.getOrNull(i) == best
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        value,
                                        style = Theme[typography][bodySmall].copy(fontWeight = if (isBest) FontWeight.SemiBold else FontWeight.Normal),
                                        color = if (isBest) Theme[colors][success] else Theme[colors][text],
                                    )
                                    val n = row.numbers.getOrNull(i)
                                    if (row.bar != null && n != null && n > 0) CatalogueBar(Catalogue.priceFraction(n, top), row.bar, Modifier.fillMaxWidth())
                                }
                            }
                            repeat(Catalogue.MAX_COMPARE - models.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}


/** Image, video, embedding and speech models Magpie routes: a tile per kind, a tap lists its models. */
@Composable
private fun CatalogueBeyond(extra: MagpieLoad<CatalogueExtraReply>, onCopy: (String) -> Unit, initialKind: CatalogueKindId?) {
    var open by remember { mutableStateOf(initialKind) }
    var all by remember { mutableStateOf(false) }
    MagpieCard(title = stringResource(Res.string.magpie_catalogue_beyond_title), subtitle = stringResource(Res.string.magpie_catalogue_beyond_hint)) {
        val reply = extra.value
        when {
            reply == null && extra.error != null -> {
                MagpieNotice(stringResource(Res.string.magpie_catalogue_beyond_failed, extra.error), MagpieTone.Warn)
                Button(stringResource(Res.string.magpie_retry), onClick = extra.retry, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            }
            reply == null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(3) { Skeleton(Modifier.weight(1f).height(64.dp)) } }
            else -> {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth < 560.dp) {
                        // A phone lists the kinds as rows, their names in full.
                        Column {
                            CatalogueKindId.entries.forEachIndexed { i, kind ->
                                val k = reply.of(kind)
                                if (i > 0) MagpieDivider()
                                MagpieRow(
                                    title = catalogueKindLabel(kind),
                                    detail = catalogueKindDetail(k.count, k.providers),
                                    value = magpieCount(k.distinct),
                                    icon = catalogueKindIcon(kind),
                                    tone = if (open == kind) MagpieTone.Accent else MagpieTone.Neutral,
                                    onClick = if (k.count > 0) ({ open = if (open == kind) null else kind; all = false }) else null,
                                )
                            }
                        }
                    } else {
                        CatalogueGrid(CatalogueKindId.entries, minWidth = 150.dp, maxColumns = 5) { kind, modifier ->
                            CatalogueKindTile(kind, reply, open == kind, modifier) { open = if (open == kind) null else kind; all = false }
                        }
                    }
                }
                val kind = open
                if (kind != null) {
                    val k = reply.of(kind)
                    val shown = if (all) k.models else k.models.take(40)
                    Text(stringResource(Res.string.magpie_catalogue_beyond_routes, k.count), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        shown.forEach { m ->
                            Row(
                                Modifier.border(1.dp, Theme[colors][stroke], RoundedCornerShape(50)).clickable { onCopy(m.id) }.padding(horizontal = 10.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(m.name.ifBlank { m.id }, style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = if (m.off) Theme[colors][textTertiary] else Theme[colors][text], maxLines = 1)
                                Text(m.providerName, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                            }
                        }
                        if (k.models.size > shown.size) {
                            Text(
                                stringResource(Res.string.magpie_catalogue_show_more, k.models.size - shown.size),
                                style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                                color = Theme[colors][accent],
                                modifier = Modifier.clickable { all = true }.padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun catalogueKindDetail(count: Int, providers: Int): String =
    if (count > 0) pluralStringResource(Res.plurals.magpie_catalogue_routes_n, count, count) + " · " + pluralStringResource(Res.plurals.magpie_catalogue_providers_n, providers, providers)
    else stringResource(Res.string.magpie_catalogue_none)

/** One kind of model beyond chat as a tile: what it is, how many, a tap lists them. */
@Composable
private fun CatalogueKindTile(kind: CatalogueKindId, reply: CatalogueExtraReply, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val k = reply.of(kind)
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        modifier
            .background(if (on) Theme[colors][accentSoft] else Theme[colors][well], shape)
            .border(1.dp, if (on) Theme[colors][accent].copy(alpha = 0.5f) else Theme[colors][stroke], shape)
            .then(if (k.count > 0) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            UnstyledIcon(catalogueKindIcon(kind), contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
            Text(catalogueKindLabel(kind), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary], maxLines = 2)
        }
        Text(magpieCount(k.distinct), style = Theme[typography][bodySmall].copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        Text(catalogueKindDetail(k.count, k.providers), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2)
    }
}

@Composable
private fun catalogueKindLabel(kind: CatalogueKindId): String = stringResource(
    when (kind) {
        CatalogueKindId.Image -> Res.string.magpie_catalogue_kind_image
        CatalogueKindId.Video -> Res.string.magpie_catalogue_kind_video
        CatalogueKindId.Embedding -> Res.string.magpie_catalogue_kind_embedding
        CatalogueKindId.Speech -> Res.string.magpie_catalogue_kind_speech
        CatalogueKindId.Transcription -> Res.string.magpie_catalogue_kind_transcription
    },
)

private fun catalogueKindIcon(kind: CatalogueKindId): ImageVector = when (kind) {
    CatalogueKindId.Image -> Lucide.Image
    CatalogueKindId.Video -> Lucide.Film
    CatalogueKindId.Embedding -> Lucide.Binary
    CatalogueKindId.Speech -> Lucide.AudioLines
    CatalogueKindId.Transcription -> Lucide.Mic
}

/** Everything about one model, with Copy and Compare. */
@Composable
private fun CatalogueDetailSheet(
    m: CatalogueModel,
    use: CatalogueUse,
    hermes: Boolean,
    inCompare: Boolean,
    canAdd: Boolean,
    onCompare: () -> Unit,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(m.name, m.id)
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CatalogueTags(m, use, hermes)
            Column {
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_context), catalogueTokens(m.context))
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_max_out), catalogueTokens(m.maxOutput))
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_input), cataloguePrice(m.priceIn))
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_output), cataloguePrice(m.priceOut))
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_cache), cataloguePrice(m.priceCacheRead))
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_cache_write), cataloguePrice(m.price(3)))
                MagpieKeyValue(
                    stringResource(Res.string.magpie_catalogue_row_reasoning),
                    if (m.reasoning) m.levels.joinToString(" · ").ifBlank { stringResource(Res.string.magpie_catalogue_yes) } else stringResource(Res.string.magpie_catalogue_no),
                )
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_can), m.caps.map { catalogueCapLabel(it) }.joinToString(" · ").ifBlank { stringResource(Res.string.magpie_catalogue_text_only) })
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_speed), catalogueSpeed(use.tps))
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_first_token), use.ttftMs?.let { magpieDuration(it) } ?: "—")
                if (use.n > 0) MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_timed), magpieCount(use.n))
                MagpieKeyValue(
                    stringResource(Res.string.magpie_catalogue_row_used),
                    if (use.calls > 0) magpieCount(use.calls) + if (use.across) "*" else "" else "—",
                )
                MagpieKeyValue(stringResource(Res.string.magpie_catalogue_row_hermes), if (use.hermes > 0) magpieCount(use.hermes) else stringResource(Res.string.magpie_catalogue_not_used_short))
            }
            if (use.across) Text(stringResource(Res.string.magpie_catalogue_across_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(stringResource(Res.string.magpie_catalogue_copy_id), onClick = onCopy, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Copy, modifier = Modifier.weight(1f))
                Button(
                    stringResource(if (inCompare) Res.string.magpie_catalogue_compare_remove else Res.string.magpie_catalogue_compare),
                    onClick = onCompare,
                    variant = if (inCompare) ButtonVariant.Secondary else ButtonVariant.Primary,
                    enabled = inCompare || canAdd,
                    leadingIcon = if (inCompare) Lucide.Check else Lucide.GitCompare,
                    modifier = Modifier.weight(1f),
                )
            }
            if (!inCompare && !canAdd) {
                Text(stringResource(Res.string.magpie_catalogue_compare_full), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * [count] cells in a row of [columns] slots [gap] apart, all as tall as the tallest: each is composed once to
 * measure and once, stretched, to show, so a wrapping row of chips can't be under-measured.
 */
@Composable
private fun CatalogueEqualRow(columns: Int, gap: Dp, count: Int, cell: @Composable (Int, Modifier) -> Unit) {
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gapPx = gap.roundToPx()
        val width = ((constraints.maxWidth - gapPx * (columns - 1)) / columns).coerceAtLeast(0)
        val natural = subcompose("measure") { repeat(count) { cell(it, Modifier) } }
            .map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
        val height = natural.maxOfOrNull { it.height } ?: 0
        val shown = subcompose("show") { repeat(count) { cell(it, Modifier.fillMaxHeight()) } }
            .map { it.measure(Constraints.fixed(width, height)) }
        layout(constraints.maxWidth, height) {
            shown.forEachIndexed { i, p -> p.placeRelative(i * (width + gapPx), 0) }
        }
    }
}
