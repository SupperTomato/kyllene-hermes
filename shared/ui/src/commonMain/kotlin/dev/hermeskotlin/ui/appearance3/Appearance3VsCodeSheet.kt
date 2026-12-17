package dev.hermeskotlin.ui.appearance3

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3Marketplace
import dev.hermeskotlin.core.appearance3.Appearance3MarketplaceExtension
import dev.hermeskotlin.core.appearance3.Appearance3VsCodeTheme
import dev.hermeskotlin.core.appearance3.appearance3ParsePalette
import dev.hermeskotlin.core.appearance3.appearance3ParseVsCodeTheme
import dev.hermeskotlin.core.appearance3.appearance3VsCodeIsDark
import dev.hermeskotlin.core.appearance3.appearance3VsCodePalette
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** What the VS Code sheet shows: a search's results, one extension's themes, or where it went wrong. */
internal sealed interface Appearance3VsCodeStep {
    data object Idle : Appearance3VsCodeStep
    data object Searching : Appearance3VsCodeStep
    data class Results(val found: List<Appearance3MarketplaceExtension>) : Appearance3VsCodeStep
    data class Fetching(val extension: Appearance3MarketplaceExtension) : Appearance3VsCodeStep
    data class Themes(val extension: Appearance3MarketplaceExtension, val themes: List<Appearance3VsCodeTheme>) : Appearance3VsCodeStep
    data class Failed(val message: String?) : Appearance3VsCodeStep
}

/**
 * Import a colour theme from the VS Code Marketplace (Hermes Desktop's marketplace themes): search on a tap, download an
 * extension on a tap, and apply one of its colour themes to the palette — a dark theme to the dark colours, a light one
 * to the light. Only the theme's JSON is read; the extension is kept in memory and dropped.
 */
@Composable
internal fun Appearance3VsCodeSheet(
    visible: Boolean,
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val market = remember(visible) { if (visible) KoinPlatform.getKoinOrNull()?.getOrNull<Appearance3Marketplace>() else null }
    val query = rememberTextFieldState()
    var step by remember { mutableStateOf<Appearance3VsCodeStep>(Appearance3VsCodeStep.Idle) }
    var applied by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    fun run(next: Appearance3VsCodeStep, work: suspend () -> Appearance3VsCodeStep) {
        job?.cancel()
        step = next
        job = scope.launch {
            step = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Appearance3VsCodeStep.Failed(e.message)
            }
        }
    }
    val search = { run(Appearance3VsCodeStep.Searching) { Appearance3VsCodeStep.Results(market!!.search(query.text.toString())) } }
    BottomSheet(visible = visible, onDismiss = { job?.cancel(); onDismiss() }) {
        SheetHeader(stringResource(Res.string.a3_vscode_title), stringResource(Res.string.a3_vscode_detail))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                state = query,
                placeholder = stringResource(Res.string.a3_vscode_search_hint),
                leadingIcon = Lucide.Search,
                modifier = Modifier.weight(1f),
                onKeyboardAction = { if (market != null) search() },
            )
            Button(stringResource(Res.string.a3_vscode_search), onClick = search, enabled = market != null, size = ButtonSize.Small)
        }
        applied?.let { Note(it) }
        Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 460.dp).padding(horizontal = 12.dp)) {
            when (val now = step) {
                Appearance3VsCodeStep.Idle -> Note(stringResource(Res.string.a3_vscode_idle))
                Appearance3VsCodeStep.Searching, is Appearance3VsCodeStep.Fetching -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
                is Appearance3VsCodeStep.Failed -> Note(now.message ?: stringResource(Res.string.a3_vscode_failed), error = true)
                is Appearance3VsCodeStep.Results -> if (now.found.isEmpty()) Note(stringResource(Res.string.a3_vscode_none)) else LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(now.found, key = { it.id }) { ext ->
                        Row2(ext.displayName, stringResource(Res.string.a3_vscode_by, ext.publisher, ext.installs.toString())) {
                            run(Appearance3VsCodeStep.Fetching(ext)) {
                                val read = market!!.themes(ext.id)
                                val themes = read.themes.mapNotNull { appearance3ParseVsCodeTheme(it.contents, it.label, it.uiTheme) }
                                if (themes.isEmpty()) Appearance3VsCodeStep.Failed(null) else Appearance3VsCodeStep.Themes(ext, themes)
                            }
                        }
                    }
                }
                is Appearance3VsCodeStep.Themes -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(now.themes) { theme ->
                        val dark = remember(theme) { appearance3VsCodeIsDark(theme) }
                        val palette = remember(theme) { appearance3VsCodePalette(theme) }
                        val swatch = remember(palette) { appearance3ParsePalette(palette) }
                        val darkLabel = stringResource(Res.string.a3_vscode_dark)
                        val lightLabel = stringResource(Res.string.a3_vscode_light)
                        val doneWords = stringResource(if (dark) Res.string.a3_vscode_applied_dark else Res.string.a3_vscode_applied_light, theme.name)
                        Row2(theme.name, if (dark) darkLabel else lightLabel, swatch["background"], swatch["accent"]) {
                            val source = "VS Code · ${theme.name} (${now.extension.id})"
                            onUpdate {
                                val a3 = it.appearance3
                                it.copy(
                                    appearance3 = if (dark) a3.copy(customPalette = true, paletteDark = palette, paletteSource = source)
                                    else a3.copy(customPalette = true, paletteLight = palette, paletteSource = source),
                                )
                            }
                            applied = doneWords
                        }
                    }
                }
            }
        }
        if (step is Appearance3VsCodeStep.Themes) {
            Button(stringResource(Res.string.a3_vscode_back), onClick = { step = Appearance3VsCodeStep.Idle }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Note(stringResource(Res.string.a3_vscode_privacy))
    }
}

@Composable
private fun Row2(name: String, detail: String, ground: Int? = null, dot: Int? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier.fillMaxWidth().clip(shape).handCursor().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ground != null) {
            Box(Modifier.size(28.dp).clip(shape).background(Color(ground)), contentAlignment = Alignment.Center) {
                if (dot != null) Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(Color(dot)))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = Theme[typography][body], color = Theme[colors][textColor], maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Note(words: String, error: Boolean = false) {
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][if (error) danger else textTertiary], modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}
