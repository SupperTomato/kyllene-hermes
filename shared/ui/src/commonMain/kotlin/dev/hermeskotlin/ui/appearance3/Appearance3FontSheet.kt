package dev.hermeskotlin.ui.appearance3

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3FontCategory
import dev.hermeskotlin.core.appearance3.Appearance3FontFamily
import dev.hermeskotlin.core.appearance3.Appearance3FontState
import dev.hermeskotlin.core.appearance3.Appearance3FontStore
import dev.hermeskotlin.core.appearance3.appearance3FontsMatching
import dev.hermeskotlin.core.settings.APPEARANCE3_SYSTEM_FONT
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The line every typeface is previewed with (hermex's sample). */
private const val SAMPLE = "The quick brown fox 0123"

/**
 * Settings › Appearance › Typeface (hermex's and hermes-mobile's pickers): Geist as shipped, the device's own font, on a
 * Galaxy the fonts installed on the phone, and the catalogue — searchable, grouped as sans, rounded, serif and mono.
 * A catalogue family is downloaded only when it's tapped, then drawn in its own face here and used everywhere.
 */
@Composable
internal fun Appearance3FontSheet(
    visible: Boolean,
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val store = remember { KoinPlatform.getKoinOrNull()?.getOrNull<Appearance3FontStore>() }
    val galaxy = rememberAppearance3Galaxy()
    val search = rememberTextFieldState()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Appearance3FontCategory?>(null) }
    LaunchedEffect(search) { snapshotFlow { search.text.toString() }.collect { query = it } }
    val galaxyFont = settings.appearance3Device.galaxyFont
    val typeface = settings.appearance3.typeface
    fun pick(id: String) = onUpdate {
        it.copy(appearance3 = it.appearance3.copy(typeface = id), appearance3Device = it.appearance3Device.copy(galaxyFont = ""))
    }
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.a3_typeface), stringResource(Res.string.a3_typeface_detail))
        TextField(
            state = search,
            placeholder = stringResource(Res.string.a3_font_search),
            leadingIcon = Lucide.Search,
            clearable = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        val categoryLabels = mapOf(
            Appearance3FontCategory.Sans to stringResource(Res.string.a3_font_sans),
            Appearance3FontCategory.Rounded to stringResource(Res.string.a3_font_rounded),
            Appearance3FontCategory.Serif to stringResource(Res.string.a3_font_serif),
            Appearance3FontCategory.Mono to stringResource(Res.string.a3_font_mono),
        )
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(Res.string.a3_font_all), selected = category == null, onClick = { category = null })
            Appearance3FontCategory.entries.forEach { c -> Chip(categoryLabels.getValue(c), selected = category == c, onClick = { category = c }) }
        }
        val families = remember(query, category) { appearance3FontsMatching(query, category) }
        val galaxyFonts by produceState(emptyList<Appearance3GalaxyChoice>(), galaxy, visible) {
            if (visible && galaxy != null) value = runCatching { galaxy.installed() }.getOrDefault(emptyList())
        }
        val shownGalaxy = galaxyFonts.filter { query.isBlank() || query.trim().lowercase() in it.label.lowercase() }
        val scope = rememberCoroutineScope()
        var galaxyProblem by remember { mutableStateOf(false) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (query.isBlank() && category == null) {
                item("geist") {
                    FontRow(stringResource(Res.string.a3_font_geist), null, selected = galaxyFont.isBlank() && typeface.isBlank(), onClick = { pick("") })
                }
                item("system") {
                    FontRow(
                        stringResource(Res.string.a3_font_system),
                        FontFamily.Default,
                        selected = galaxyFont.isBlank() && typeface == APPEARANCE3_SYSTEM_FONT,
                        onClick = { pick(APPEARANCE3_SYSTEM_FONT) },
                    )
                }
            }
            if (galaxy != null && shownGalaxy.isNotEmpty() && category == null) {
                item("galaxy-header") { Header(stringResource(Res.string.a3_font_galaxy)) }
                items(shownGalaxy, key = { "galaxy:" + it.pkg }) { choice ->
                    val preview by produceState<FontFamily?>(null, choice.pkg) { value = runCatching { galaxy.preview(choice.pkg) }.getOrNull() }
                    FontRow(choice.label, preview, selected = galaxyFont == choice.pkg, onClick = {
                        scope.launch {
                            val copied = runCatching { galaxy.copy(choice.pkg) }.getOrDefault(false)
                            galaxyProblem = !copied
                            if (copied) onUpdate { it.copy(appearance3Device = it.appearance3Device.copy(galaxyFont = choice.pkg)) }
                        }
                    })
                }
                if (galaxyProblem) item("galaxy-problem") { Note(stringResource(Res.string.a3_font_galaxy_failed), error = true) }
            }
            item("catalogue-header") { Header(stringResource(Res.string.a3_font_catalogue)) }
            if (families.isEmpty()) item("none") { Note(stringResource(Res.string.a3_font_none, query.trim())) }
            items(families, key = { "font:" + it.id }) { family ->
                CatalogueRow(family, store, selected = galaxyFont.isBlank() && typeface == family.id, onPick = { pick(family.id) })
            }
            item("source") { Note(stringResource(Res.string.a3_font_source)) }
        }
    }
}

@Composable
private fun CatalogueRow(family: Appearance3FontFamily, store: Appearance3FontStore?, selected: Boolean, onPick: () -> Unit) {
    val state = store?.state(family.id)?.collectAsState()?.value ?: Appearance3FontState.NotInstalled
    val face = remember(state) { if (state == Appearance3FontState.Installed) store?.installedFiles(family.id)?.let { runCatching { dev.hermeskotlin.designsystem.hermesFontFamilyFromFiles(it) }.getOrNull() } else null }
    val scope = rememberCoroutineScope()
    FontRow(
        family.name,
        face,
        selected = selected,
        // A tap downloads the family (when it isn't here) and makes it the app's: until it's in, the app stays in Geist.
        onClick = {
            if (state !is Appearance3FontState.Installed && state !is Appearance3FontState.Downloading) store?.download(family.id)
            onPick()
        },
        trailing = {
            when (state) {
                Appearance3FontState.Installed -> if (!selected) Button(
                    stringResource(Res.string.a3_font_delete),
                    onClick = { scope.launch { store?.delete(family.id) } },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Trash2,
                    accessibleLabel = stringResource(Res.string.a3_font_delete_named, family.name),
                )
                is Appearance3FontState.Downloading -> Spinner()
                else -> Text(appearance3Size(family.bytes), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        },
        detail = when (state) {
            is Appearance3FontState.Failed -> stringResource(Res.string.a3_font_failed)
            is Appearance3FontState.Downloading -> stringResource(Res.string.a3_font_downloading)
            Appearance3FontState.NotInstalled -> stringResource(Res.string.a3_font_tap_download)
            Appearance3FontState.Installed -> null
        },
        detailIsError = state is Appearance3FontState.Failed,
        icon = if (state == Appearance3FontState.NotInstalled) Lucide.Download else null,
    )
}

/** One typeface: its name over a sample line, both drawn in [face] (Geist while it isn't on the device). */
@Composable
private fun FontRow(
    name: String,
    face: FontFamily?,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    detail: String? = null,
    detailIsError: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) Theme[colors][accentSoft] else androidx.compose.ui.graphics.Color.Transparent, shape)
            .handCursor()
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val bodyStyle = Theme[typography][body]
            Text(name, style = if (face != null) bodyStyle.copy(fontFamily = face) else bodyStyle, color = Theme[colors][textColor], maxLines = 1, overflow = TextOverflow.Ellipsis)
            val small = Theme[typography][bodySmall]
            Text(SAMPLE, style = if (face != null) small.copy(fontFamily = face) else small, color = Theme[colors][textTertiary], maxLines = 1)
            if (detail != null) Text(detail, style = Theme[typography][caption], color = Theme[colors][if (detailIsError) danger else textTertiary])
        }
        if (icon != null) androidx.compose.foundation.Image(
            icon, contentDescription = null,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Theme[colors][textTertiary]),
            modifier = Modifier.padding(2.dp),
        )
        trailing?.invoke()
    }
}

@Composable
private fun Header(words: String) {
    Text(words, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 2.dp))
}

@Composable
private fun Note(words: String, error: Boolean = false) {
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][if (error) danger else textTertiary], modifier = Modifier.padding(10.dp))
}

/** A size in KB or MB, as the picker shows a download's. */
internal fun appearance3Size(bytes: Long): String =
    if (bytes >= 1_000_000) "${(bytes / 100_000) / 10.0} MB" else "${(bytes + 999) / 1000} KB"

/** One Galaxy font installed on the phone. */
data class Appearance3GalaxyChoice(val pkg: String, val label: String)

/** The Galaxy fonts installed on a Samsung phone (hermes-next-android's HermesFonts), copied into the app when picked. */
interface Appearance3Galaxy {
    /** The installed fonts, by name (reads the package list). */
    suspend fun installed(): List<Appearance3GalaxyChoice>

    /** [pkg]'s font, for its row. */
    suspend fun preview(pkg: String): FontFamily?

    /** Copies [pkg]'s font file into the app, so the next start needs neither the package list nor the package. */
    suspend fun copy(pkg: String): Boolean
}

/** This phone's Galaxy fonts; null where there are none to read (the desktop). */
@Composable
internal expect fun rememberAppearance3Galaxy(): Appearance3Galaxy?
