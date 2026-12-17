package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as WindowDialog
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.DictationReviewStore
import dev.hermeskotlin.core.voice.ReviewedDictation
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.dictation3Clock
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.Listening2
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › Voice › Keep dictations to review (off) and Review dictations: the gateway's dictations of the last seven
 * days with their recordings, kept on this device, to play back and put right. A correction is learned like one made in
 * the composer (Learn words), so the same mistake is spelled right next time. Shown only where the app keeps them.
 */
@Composable
internal fun Dictation3ReviewRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val store = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<DictationReviewStore>() }.getOrNull() } ?: return
    LaunchedEffect(store) { store.load() }
    val items by store.items.collectAsState()
    val keep = settings.dictation3.keepForReview
    Divider()
    SwitchRow(
        title = stringResource(Res.string.dict3_review_keep),
        detail = stringResource(Res.string.dict3_review_keep_detail),
        checked = keep,
        onCheckedChange = { on -> onUpdate { it.copy(dictation3 = it.dictation3.copy(keepForReview = on)) } },
    )
    if (!keep && items.isEmpty()) return
    val title = stringResource(Res.string.dict3_review_title)
    val detail = if (items.isEmpty()) stringResource(Res.string.dict3_review_none) else pluralStringResource(Res.plurals.dict3_review_count, items.size, items.size)
    if (!settingShown(title, detail)) return
    var open by remember { mutableStateOf(false) }
    Divider()
    NavRow(title, detail, Lucide.AudioLines, onClick = { open = true })
    if (open) Dictation3ReviewPage(store, items, settings, onDismiss = { open = false })
}

@Composable
private fun Dictation3ReviewPage(store: DictationReviewStore, items: List<ReviewedDictation>, settings: AppSettings, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val player = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SpeechPlayer>() }.getOrNull() }
    var playing by remember { mutableStateOf<Pair<String, Job>?>(null) }
    var fixing by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    fun play(item: ReviewedDictation) {
        playing?.second?.cancel()
        if (playing?.first == item.id) {
            playing = null
            return
        }
        val speaker = player ?: return
        val job = scope.launch {
            try {
                store.audio(item.id)?.let { speaker.play(SpokenAudio(it, item.mimeType)) }
            } finally {
                if (playing?.first == item.id) playing = null
            }
        }
        playing = item.id to job
    }
    WindowDialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        Column(Modifier.fillMaxSize().background(Theme[colors][background]).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(Lucide.ArrowLeft, stringResource(Res.string.common_back), onDismiss)
                Text(stringResource(Res.string.dict3_review_title), Modifier.weight(1f), style = Theme[typography][title], color = Theme[colors][text])
                if (items.isNotEmpty()) IconButton(Lucide.Trash2, stringResource(Res.string.dict3_review_clear), { confirmClear = true })
            }
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.dict3_review_empty), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items, key = { it.id }) { item ->
                        Dictation3ReviewCard(
                            item = item,
                            playing = playing?.first == item.id,
                            fixing = fixing == item.id,
                            onPlay = { play(item) },
                            onFix = { fixing = item.id },
                            onSave = { fixed ->
                                fixing = null
                                scope.launch {
                                    store.correct(item.id, fixed)
                                    // Learned as a correction made in the composer is (Settings › Voice › Learn words).
                                    Listening2.learn(item.heard, fixed, settings)
                                }
                            },
                            onCancelFix = { fixing = null },
                            onDelete = { scope.launch { store.delete(item.id) } },
                        )
                    }
                }
            }
        }
        Dialog(
            visible = confirmClear,
            onDismissRequest = { confirmClear = false },
            title = stringResource(Res.string.dict3_review_clear),
            message = stringResource(Res.string.dict3_review_clear_detail),
            actions = {
                Button(stringResource(Res.string.common_cancel), onClick = { confirmClear = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.dict3_review_clear), onClick = {
                    confirmClear = false
                    scope.launch { store.clear() }
                }, size = ButtonSize.Small)
            },
        )
    }
}

@Composable
private fun Dictation3ReviewCard(
    item: ReviewedDictation,
    playing: Boolean,
    fixing: Boolean,
    onPlay: () -> Unit,
    onFix: () -> Unit,
    onSave: (String) -> Unit,
    onCancelFix: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier.fillMaxWidth().background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${messageTime(item.at / 1000.0, uses24HourClock())} · ${dictation3Clock(item.millis)}",
                Modifier.weight(1f),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
            IconButton(if (playing) Lucide.Square else Lucide.Play, stringResource(if (playing) Res.string.dict3_memo_stop_playing else Res.string.dict3_review_play), onPlay, iconSize = 16.dp)
            if (!fixing) IconButton(Lucide.Pencil, stringResource(Res.string.dict3_review_fix), onFix, iconSize = 16.dp)
            IconButton(Lucide.Trash2, stringResource(Res.string.dict3_notes_delete), onDelete, iconSize = 16.dp)
        }
        if (fixing) {
            val words = rememberTextFieldState(item.fixed ?: item.heard)
            Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(words, Modifier.fillMaxWidth(), singleLine = false, maxLines = 8)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    Button(stringResource(Res.string.common_cancel), onClick = onCancelFix, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                    Button(stringResource(Res.string.dict3_review_save), onClick = { onSave(words.text.toString()) }, size = ButtonSize.Small)
                }
            }
        } else {
            val fixed = item.fixed
            if (fixed != null) {
                Text(item.heard, Modifier.padding(end = 8.dp), style = Theme[typography][bodySmall].copy(textDecoration = TextDecoration.LineThrough), color = Theme[colors][textTertiary])
                Text(fixed, Modifier.padding(end = 8.dp), style = Theme[typography][body], color = Theme[colors][text])
            } else {
                Text(item.heard, Modifier.padding(end = 8.dp), style = Theme[typography][body], color = Theme[colors][text])
            }
        }
    }
}
