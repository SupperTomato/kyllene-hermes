package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.BotDetails
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.memorybots.CatalogPersona
import dev.hermeskotlin.core.memorybots.DocKind
import dev.hermeskotlin.core.memorybots.DocRef
import dev.hermeskotlin.core.memorybots.PersonaCatalog
import dev.hermeskotlin.core.memorybots.PersonaDraft
import dev.hermeskotlin.core.memorybots.PersonaPreset
import dev.hermeskotlin.core.memorybots.PersonaStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

private inline fun <reified T : Any> memoryBotsKoin(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

/** The gateway the bots are on now, which a bot's SOUL versions and drafts are kept under. */
private fun botsGateway(): String? = memoryBotsKoin<BotsApi>()?.gateway?.value

internal fun soulDocRef(gateway: String, profile: String, label: String) = DocRef(gateway, profile, DocKind.Soul, "SOUL.md", label = "$label · SOUL.md")

/**
 * A bot's SOUL.md saved from its editor: first a review of the line diff; saving reads the SOUL again and, when it
 * changed meanwhile (Desktop, another device, the agent), reviews again against the new text instead of overwriting
 * it. The SOUL it replaces is kept on this device, and the bot's unsaved draft is let go.
 */
@Stable
class SoulReview internal constructor(private val profile: String?, loadSoul: suspend () -> String?) {
    private var save: (() -> Unit)? = null
    internal val flow = DocSaveFlow(
        doc = { val g = botsGateway(); if (g != null && profile != null) soulDocRef(g, profile, profile) else null },
        versions = memoryBotsVersions(),
        reread = loadSoul,
        write = { _ ->
            val g = botsGateway()
            if (g != null && profile != null) memoryBotsKoin<PersonaStore>()?.dropDraft(g, profile)
            save?.invoke()
            null
        },
    )

    /** Asks for a review of [draft] over [base], then runs [onSave]; false when there's nothing to review. */
    fun review(base: String, draft: String, onSave: () -> Unit): Boolean {
        save = onSave
        return flow.request(base, draft)
    }
}

@Composable
fun rememberSoulReview(bot: Bot?, loadDetails: suspend () -> BotDetails?): SoulReview =
    remember(bot?.name) { SoulReview(bot?.name) { loadDetails()?.soul } }

@Composable
fun SoulReviewDialog(review: SoulReview) {
    DocReviewDialog(review.flow, "SOUL.md")
}

private enum class PersonaSheet { History, Presets, Catalog }

/**
 * Under a bot's persona field: its SOUL history, presets and the persona catalog, each changing only the field (the
 * editor's Save then reviews and saves it), and its unsaved draft kept when the editor is left, offered back next
 * time. [loadedSoul] is the SOUL as read from the gateway; null until it has come.
 */
@OptIn(ExperimentalLayoutApi::class, FlowPreview::class)
@Composable
fun PersonaTools(bot: Bot, soul: TextFieldState, loadedSoul: String?) {
    val store = remember { memoryBotsKoin<PersonaStore>() } ?: return
    val gateway = remember { botsGateway() } ?: return
    var sheet by remember { mutableStateOf<PersonaSheet?>(null) }
    var draft by remember { mutableStateOf<PersonaDraft?>(null) }
    val scope = rememberCoroutineScope()
    // An unsaved draft from last time, offered once the SOUL has come and only when it differs from it.
    LaunchedEffect(bot.name, loadedSoul) {
        if (loadedSoul == null) return@LaunchedEffect
        draft = store.draft(gateway, bot.name)?.takeIf { it.text.trim() != loadedSoul.trim() }
    }
    // Keep what's typed as the bot's draft, so leaving the editor doesn't lose it.
    LaunchedEffect(bot.name, loadedSoul) {
        val base = loadedSoul ?: return@LaunchedEffect
        snapshotFlow { soul.text.toString() }.debounce(800).collect { text ->
            if (draft == null) store.keepDraft(gateway, bot.name, text.trim(), base.trim())
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        draft?.let { kept ->
            Row(
                Modifier.fillMaxWidth().background(Theme[colors][accentSoft], RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.mbots_persona_draft, versionTime(kept.savedAt)), style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
                Button(stringResource(Res.string.mbots_persona_draft_discard), onClick = {
                    draft = null
                    scope.launch { store.dropDraft(gateway, bot.name) }
                }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.mbots_persona_draft_restore), onClick = {
                    soul.setTextAndPlaceCursorAtEnd(kept.text)
                    draft = null
                }, size = ButtonSize.Small)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(Res.string.mbots_persona_history), onClick = { sheet = PersonaSheet.History }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.History, enabled = loadedSoul != null)
            Button(stringResource(Res.string.mbots_persona_presets), onClick = { sheet = PersonaSheet.Presets }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Bookmark)
            Button(stringResource(Res.string.mbots_persona_catalog), onClick = { sheet = PersonaSheet.Catalog }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.BookOpen)
        }
    }
    val use: (String) -> Unit = { text ->
        soul.setTextAndPlaceCursorAtEnd(text)
        sheet = null
    }
    DocHistorySheet(
        visible = sheet == PersonaSheet.History,
        doc = soulDocRef(gateway, bot.name, bot.label),
        current = loadedSoul ?: soul.text.toString(),
        onRestore = use,
        onDismiss = { sheet = null },
    )
    PresetsSheet(sheet == PersonaSheet.Presets, store, gateway, soul.text.toString(), onUse = use, onDismiss = { sheet = null })
    CatalogSheet(sheet == PersonaSheet.Catalog, onUse = use, onDismiss = { sheet = null })
}

@Composable
private fun PresetsSheet(visible: Boolean, store: PersonaStore, gateway: String, current: String, onUse: (String) -> Unit, onDismiss: () -> Unit) {
    var presets by remember { mutableStateOf<List<PersonaPreset>>(emptyList()) }
    val name = rememberTextFieldState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(visible) { if (visible) presets = store.presets(gateway) }
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.mbots_persona_presets), stringResource(Res.string.mbots_persona_presets_detail))
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(name, label = stringResource(Res.string.mbots_persona_preset_name), placeholder = stringResource(Res.string.mbots_persona_preset_name_example))
            Button(
                stringResource(Res.string.mbots_persona_preset_save),
                onClick = {
                    val n = name.text.toString()
                    scope.launch {
                        store.savePreset(gateway, n, current)
                        presets = store.presets(gateway)
                        name.clearText()
                    }
                },
                size = ButtonSize.Small,
                enabled = current.isNotBlank(),
            )
        }
        if (presets.isEmpty()) {
            Text(stringResource(Res.string.mbots_persona_presets_empty), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(18.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            items(presets, key = { it.name }) { preset ->
                Row(
                    Modifier.fillMaxWidth().clickable { onUse(preset.text) }.padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(preset.name, style = Theme[typography][body], color = Theme[colors][text])
                        Text(preset.text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(80), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                    }
                    IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.mbots_persona_preset_delete, preset.name), onClick = {
                        scope.launch {
                            store.deletePreset(gateway, preset.name)
                            presets = store.presets(gateway)
                        }
                    })
                }
            }
        }
    }
}

/** The bundled catalog (agency-agents, MIT), read once from the app's files. */
@OptIn(ExperimentalResourceApi::class)
private suspend fun loadCatalog(): PersonaCatalog =
    runCatching { PersonaCatalog.parse(Res.readBytes("files/memorybots_personas.json").decodeToString()) }.getOrElse { PersonaCatalog() }

@Composable
private fun CatalogSheet(visible: Boolean, onUse: (String) -> Unit, onDismiss: () -> Unit) {
    var catalog by remember { mutableStateOf<PersonaCatalog?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<CatalogPersona?>(null) }
    val query = rememberTextFieldState()
    LaunchedEffect(visible) { if (visible && catalog == null) catalog = loadCatalog() }
    BottomSheet(visible = visible, onDismiss = onDismiss, onEscape = if (preview != null) ({ preview = null }) else null) {
        val shown = preview
        val all = catalog
        if (shown != null) {
            SheetHeader("${shown.emoji} ${shown.name}".trim(), shown.description)
            Box(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                Text(shown.text, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            }
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Button(stringResource(Res.string.mbots_back), onClick = { preview = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.mbots_persona_use), onClick = { onUse(shown.text); preview = null }, size = ButtonSize.Small)
            }
            return@BottomSheet
        }
        SheetHeader(stringResource(Res.string.mbots_persona_catalog), stringResource(Res.string.mbots_persona_catalog_detail))
        if (all == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
            return@BottomSheet
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(query, placeholder = stringResource(Res.string.mbots_persona_search), clearable = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(Res.string.mbots_persona_all), selected = category == null, onClick = { category = null })
                all.categories.forEach { c -> Chip(c, selected = category == c, onClick = { category = c }) }
            }
        }
        val typed by remember { derivedQuery(query) }
        val matches = remember(all, typed, category) { all.search(typed, category) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
            items(matches, key = { it.id }) { persona ->
                Row(
                    Modifier.fillMaxWidth().clickable { preview = persona }.padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(persona.emoji.ifBlank { "•" }, style = Theme[typography][body], color = Theme[colors][text])
                    Column(Modifier.weight(1f)) {
                        Text(persona.name, style = Theme[typography][body], color = Theme[colors][text])
                        Text(persona.description, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2)
                    }
                }
            }
        }
        Text(stringResource(Res.string.mbots_persona_catalog_credit, all.source, all.license), style = Theme[typography][caption], color = Theme[colors][textMuted], modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
    }
}

private fun derivedQuery(state: TextFieldState) = androidx.compose.runtime.derivedStateOf { state.text.toString() }
