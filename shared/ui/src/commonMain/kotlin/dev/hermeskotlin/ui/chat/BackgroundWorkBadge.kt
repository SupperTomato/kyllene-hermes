package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.chat.BackgroundWork
import dev.hermeskotlin.core.chat.ChatHost
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * A dot on the chat options button while the open chat has background processes or subagents going (Settings ›
 * Background work). Reads the tracker straight from Koin, so a screen drawn without it (a preview) shows none.
 */
@Composable
internal fun BackgroundWorkDot(modifier: Modifier = Modifier) {
    val sources = remember {
        runCatching {
            val koin = KoinPlatform.getKoinOrNull()
            koin?.getOrNull<AttentionTracker>()?.background to koin?.getOrNull<ChatHost>()
        }.getOrNull()
    }
    val all by (sources?.first ?: EMPTY).collectAsState()
    val session by (sources?.second?.session ?: NO_SESSION).collectAsState()
    val stateFlow = session?.state
    val open by (stateFlow ?: flowOf(null)).collectAsState(initial = null)
    val work = open?.storedSessionId?.let { all[it] } ?: return
    if (!work.any) return
    val said = stringResource(Res.string.chat_background_work, work.total)
    Box(
        modifier
            .offset(x = (-6).dp, y = 6.dp)
            .padding(1.dp)
            .size(8.dp)
            .background(Theme[colors][accent], CircleShape)
            .semantics { contentDescription = said },
    )
}

private val EMPTY: StateFlow<Map<String, BackgroundWork>> = MutableStateFlow(emptyMap())
private val NO_SESSION = MutableStateFlow(null)
