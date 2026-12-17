package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Repeat
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.ReplyRetry
import dev.hermeskotlin.core.chat.compareSeed
import dev.hermeskotlin.core.chat.regenerateTarget
import dev.hermeskotlin.core.chat.retryReplyOn
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.models.HiddenTurnRunner
import dev.hermeskotlin.core.models.ModelOption
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin

/** Running a reply's question on another model: again in the chat, or beside the reply. */
enum class ReplyModelAction { Retry, Compare }

/** A reply's answer from another model, shown beside it: [text] so far, until it [done]s or fails with [error]. */
data class ReplyComparison(val model: String, val text: String = "", val done: Boolean = false, val error: String? = null)

/** The reply menu's "on another model" actions for the open chat, and what they're doing. */
@Stable
class ReplyModelActions internal constructor(
    private val session: ChatSession?,
    private val runner: HiddenTurnRunner?,
    private val scope: CoroutineScope,
) {
    /** The action and reply a model is being picked for. */
    var picking by mutableStateOf<Pair<ReplyModelAction, String>?>(null)
        internal set

    /** Picked, waiting for a yes: it runs a real turn, which costs. [message] is the gateway's for a pricey model. */
    var confirming by mutableStateOf<PendingReplyModel?>(null)
        internal set

    /** The reply being run again on another model. */
    var retrying by mutableStateOf<String?>(null)
        private set

    val comparisons = mutableStateMapOf<String, ReplyComparison>()

    /** The menu rows for [message]; none while the chat can't take them. */
    internal fun items(message: ChatMessage.Assistant, retryLabel: String, compareLabel: String): List<RowMenuItem> {
        // Read, not observed: every reply follows the chat's state only through its own message.
        val state = session?.state?.value ?: return emptyList()
        if (message.streaming || state.running || retrying != null) return emptyList()
        return listOfNotNull(
            RowMenuItem(retryLabel, Lucide.Repeat) { picking = ReplyModelAction.Retry to message.key }
                .takeIf { state.regenerateTarget(message.key) != null },
            RowMenuItem(compareLabel, Lucide.GitCompare) { picking = ReplyModelAction.Compare to message.key }
                .takeIf { runner != null && state.compareSeed(message.key) != null && comparisons[message.key]?.done != false },
        )
    }

    internal fun pick(model: ModelOption) {
        val (action, key) = picking ?: return
        picking = null
        confirming = PendingReplyModel(action, key, model)
    }

    internal fun run(pending: PendingReplyModel, confirmExpensive: Boolean = false) {
        confirming = null
        val chat = session ?: return
        when (pending.action) {
            ReplyModelAction.Retry -> scope.launch {
                retrying = pending.replyKey
                try {
                    val outcome = chat.retryReplyOn(pending.replyKey, pending.model, confirmExpensive)
                    if (outcome is ReplyRetry.NeedsConfirmation) confirming = pending.copy(expensive = outcome.message)
                } finally {
                    retrying = null
                }
            }
            ReplyModelAction.Compare -> {
                val runner = runner ?: return
                val (seed, question) = chat.state.value.compareSeed(pending.replyKey) ?: return
                val key = pending.replyKey
                comparisons[key] = ReplyComparison(pending.model.id)
                scope.launch {
                    val result = runner.run(chat.profile, pending.model.id, pending.model.provider, question, seed) { text ->
                        comparisons[key] = ReplyComparison(pending.model.id, text)
                    }
                    comparisons[key] = ReplyComparison(
                        model = result.model ?: pending.model.id,
                        text = result.text,
                        done = true,
                        error = when {
                            result.dropped -> "dropped"
                            result.timedOut -> "timeout"
                            result.status != "complete" || result.text.isBlank() -> result.error ?: result.errorCode ?: result.status ?: "no answer"
                            else -> null
                        },
                    )
                }
            }
        }
    }

    internal fun dismissComparison(key: String) {
        comparisons.remove(key)
    }
}

/** A pick for [action] on [replyKey], and the gateway's word when [model] is an expensive one. */
data class PendingReplyModel(val action: ReplyModelAction, val replyKey: String, val model: ModelOption, val expensive: String? = null)

val LocalReplyModelActions = staticCompositionLocalOf<ReplyModelActions?> { null }

/** The actions for the open chat [session]; null without one. */
@Composable
internal fun rememberReplyModelActions(session: ChatSession?): ReplyModelActions? {
    val scope = rememberCoroutineScope()
    val koin = getKoin()
    return remember(session) {
        session?.let { ReplyModelActions(it, koin.getOrNull<GatewayConnection>()?.let(::HiddenTurnRunner), scope) }
    }
}

/** The menu rows [ReplyModelActions.items] gives, with their words. */
@Composable
internal fun replyModelItems(message: ChatMessage.Assistant): List<RowMenuItem> {
    val actions = LocalReplyModelActions.current ?: return emptyList()
    return actions.items(message, stringResource(Res.string.models_usage_retry_on), stringResource(Res.string.models_usage_compare_with))
}

/** The model picker and the cost confirmation for [actions]. */
@Composable
internal fun ReplyModelActionsDialogs(actions: ReplyModelActions?, state: ChatState, picker: ModelPickerState, onRefresh: () -> Unit) {
    actions ?: return
    val picking = actions.picking
    ModelSheet(
        visible = picking != null,
        onDismiss = { actions.picking = null },
        state = state,
        picker = picker,
        onRefresh = onRefresh,
        onSelectModel = actions::pick,
        onSelectEffort = {},
        onFast = {},
        modelOnly = true,
        note = stringResource(
            if (picking?.first == ReplyModelAction.Compare) Res.string.models_usage_compare_note else Res.string.models_usage_retry_note,
        ),
    )
    val pending = actions.confirming
    Dialog(
        visible = pending != null,
        onDismissRequest = { actions.confirming = null },
        title = stringResource(
            if (pending?.action == ReplyModelAction.Compare) Res.string.models_usage_compare_title else Res.string.models_usage_retry_title,
            pending?.model?.id.orEmpty(),
        ),
        message = pending?.expensive ?: stringResource(
            if (pending?.action == ReplyModelAction.Compare) Res.string.models_usage_compare_cost else Res.string.models_usage_retry_cost,
        ),
        actions = {
            Button(stringResource(Res.string.models_usage_cancel), onClick = { actions.confirming = null }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.models_usage_run), onClick = { pending?.let { actions.run(it, confirmExpensive = it.expensive != null) } })
        },
    )
}

/** Another model's answer to the reply's question, under the reply. */
@Composable
internal fun ReplyComparisonCard(message: ChatMessage.Assistant) {
    val actions = LocalReplyModelActions.current ?: return
    val comparison = actions.comparisons[message.key] ?: return
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier.fillMaxWidth().padding(top = 6.dp).background(Theme[colors][surface2], shape).border(1.dp, Theme[colors][stroke], shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.models_usage_compared_with, comparison.model),
                style = Theme[typography][caption].copy(fontFamily = Theme[typography][code].fontFamily),
                color = Theme[colors][textSecondary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!comparison.done) Spinner()
            else Button(stringResource(Res.string.models_usage_dismiss), onClick = { actions.dismissComparison(message.key) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        comparison.error?.let { Text(stringResource(Res.string.models_usage_compare_failed, it), style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
        if (comparison.text.isNotBlank()) MarkdownText(comparison.text)
    }
}
