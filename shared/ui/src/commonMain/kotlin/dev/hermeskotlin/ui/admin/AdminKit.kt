package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.halo
import dev.hermeskotlin.designsystem.components.verticalScrollWithBar
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.PageRowHeight
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.app_try_again
import dev.hermeskotlin.ui.resources.common_cancel
import dev.hermeskotlin.ui.resources.gwadmin_load_failed
import dev.hermeskotlin.ui.resources.gwadmin_refresh
import dev.hermeskotlin.ui.sessions.SubpageHeader
import org.jetbrains.compose.resources.stringResource

/**
 * A gateway-admin page over the app, as Saved logins is: its header with Back and a refresh, then [content] in a
 * scrolling column. [loading] shows a spinner by the title while the page is read again.
 */
@Composable
internal fun AdminScaffold(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    loading: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Theme[colors][background])
            .halo()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            LunaHermesBar(title, onBack = onBack, subtitle = subtitle?.takeIf { it.isNotBlank() }) {
                when {
                    loading -> Box(Modifier.size(MinTouchTarget), contentAlignment = Alignment.Center) { Spinner(Modifier.size(18.dp)) }
                    onRefresh != null -> IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.gwadmin_refresh), onClick = onRefresh)
                }
            }
            val body = Modifier.fillMaxWidth().weight(1f)
            // The shared rows take their Luna look here: sentence-case labels over glass cards, tinted icons.
            LunaHermesLook {
                Column(
                    (if (scroll) body.verticalScrollWithBar() else body).padding(start = LunaHermesEdge, end = LunaHermesEdge, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    content = content,
                )
            }
        }
    }
}

/** The page couldn't be read: why, and Try again. */
@Composable
internal fun AdminLoadError(notice: AdminNotice, onRetry: () -> Unit) {
    EmptyState(Lucide.CloudOff, stringResource(Res.string.gwadmin_load_failed), noticeText(notice), error = true) {
        Button(stringResource(Res.string.app_try_again), onClick = onRetry, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
    }
}

@Composable
internal fun AdminLoading() {
    // Rows of glass placeholders while the page is read, as the other lists load.
    Box(Modifier.fillMaxWidth().heightIn(min = 160.dp)) { dev.hermeskotlin.ui.components.ListSkeleton() }
}

@Composable
internal fun noticeText(notice: AdminNotice): String =
    notice.res?.let { if (notice.args.isEmpty()) stringResource(it) else stringResource(it, *notice.args.toTypedArray()) } ?: notice.raw.orEmpty()

/** What the last action left: in red when it failed. Selectable on the desktop, so it can go in a report. */
@Composable
internal fun AdminNoticeLine(notice: AdminNotice?) {
    notice ?: return
    CopyableOnDesktop {
        Text(
            noticeText(notice),
            style = Theme[typography][bodySmall],
            color = if (notice.error) Theme[colors][danger] else Theme[colors][success],
            modifier = Modifier.padding(horizontal = LunaHermesEdge),
        )
    }
}

/** Grey words under a section, saying what it does. */
@Composable
internal fun AdminHint(words: String) {
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = LunaHermesEdge))
}

/** A row of [title] with [value] beside or under it; the value selectable on the desktop. */
@Composable
internal fun AdminValueRow(title: String, value: String, valueColor: androidx.compose.ui.graphics.Color? = null, mono: Boolean = false) {
    Column(Modifier.fillMaxWidth().heightIn(min = PageRowHeight).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        CopyableOnDesktop {
            Text(
                value,
                style = if (mono) Theme[typography][code] else Theme[typography][bodySmall],
                color = valueColor ?: Theme[colors][textSecondary],
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** An item's name and facts, with its controls below the text when space is tight. */
@Composable
internal fun AdminItemRow(
    title: String,
    detail: String? = null,
    icon: ImageVector? = null,
    extra: String? = null,
    extraColor: androidx.compose.ui.graphics.Color? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = PageRowHeight).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        val stackActions = maxWidth < 304.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) dev.hermeskotlin.ui.settings.IconTile(icon)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(title.lines().joinToString(" "), style = Theme[typography][body], color = Theme[colors][text])
                    detail?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                    }
                    extra?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = Theme[typography][bodySmall], color = extraColor ?: Theme[colors][textTertiary])
                    }
                }
                if (!stackActions && trailing != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
                }
            }
            if (stackActions && trailing != null) LunaHermesActions(alignment = Alignment.End, content = trailing)
        }
    }
}

/** Buttons that wrap onto the next line on a narrow phone. */
@Composable
internal fun AdminButtons(content: @Composable () -> Unit) {
    LunaHermesActions(Modifier.padding(14.dp)) { content() }
}

/** A log's or a command's output: monospace, selectable on the desktop, with its own height limit. */
@Composable
internal fun AdminOutput(lines: List<String>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    CopyableOnDesktop {
        Text(
            lines.joinToString("\n"),
            style = Theme[typography][code],
            color = Theme[colors][textSecondary],
            modifier = modifier.fillMaxWidth().padding(14.dp),
        )
    }
}

/** What a confirm dialog asks: a [title], what will happen, and the word on its button. */
data class AdminAsk(val title: String, val message: String, val confirm: String, val destructive: Boolean = false, val run: () -> Unit)

/**
 * Holds the one question a page may be asking before a change. Every write in gateway admin goes through it: the
 * change runs only from the dialog's own button.
 */
class AdminConfirmState {
    var asking by mutableStateOf<AdminAsk?>(null)
        private set

    fun ask(ask: AdminAsk) {
        asking = ask
    }

    fun dismiss() {
        asking = null
    }
}

@Composable
internal fun rememberAdminConfirm(): AdminConfirmState = remember { AdminConfirmState() }

@Composable
internal fun AdminConfirmDialog(state: AdminConfirmState) {
    // Kept while the dialog fades out, so its words don't go blank.
    var shown by remember { mutableStateOf(state.asking) }
    state.asking?.let { shown = it }
    val ask = shown ?: return
    Dialog(
        visible = state.asking != null,
        onDismissRequest = state::dismiss,
        title = ask.title,
        message = ask.message,
        actions = {
            LunaHermesActions(alignment = Alignment.End) {
                Button(stringResource(Res.string.common_cancel), onClick = state::dismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(
                    ask.confirm,
                    onClick = {
                        state.dismiss()
                        ask.run()
                    },
                    variant = if (ask.destructive) ButtonVariant.Danger else ButtonVariant.Primary,
                    size = ButtonSize.Small,
                )
            }
        },
    )
}

/** Runs [onExpired] once when [model] says the sign-in expired, clearing the flag first (the model outlives the page). */
@Composable
internal fun AdminSessionExpiry(model: AdminViewModel, onExpired: () -> Unit) {
    val expired by model.sessionExpired.collectAsStateWithLifecycle()
    LaunchedEffect(expired) {
        if (expired) {
            model.consumeSessionExpired()
            onExpired()
        }
    }
}

/** One field of an [AdminForm]. [options], when given, are picked with chips instead of typed. */
data class AdminField(
    val key: String,
    val label: String,
    val placeholder: String? = null,
    val initial: String = "",
    val password: Boolean = false,
    val required: Boolean = true,
    val multiline: Boolean = false,
    val supporting: String? = null,
    val options: List<String> = emptyList(),
)

/** A small form in a dialog: its fields, and the button that sends them, which is the confirmation. */
data class AdminForm(val title: String, val message: String?, val fields: List<AdminField>, val confirm: String, val onConfirm: (Map<String, String>) -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdminFormDialog(form: AdminForm?, onDismiss: () -> Unit) {
    var shown by remember { mutableStateOf(form) }
    form?.let { shown = it }
    val current = shown ?: return
    // Fresh fields for each form: nothing typed into the last one (a key) carries over.
    val states = remember(current) { current.fields.associate { it.key to androidx.compose.foundation.text.input.TextFieldState(it.initial) } }
    val picks = remember(current) { androidx.compose.runtime.mutableStateMapOf<String, String>().apply { current.fields.filter { it.options.isNotEmpty() }.forEach { put(it.key, it.initial.ifBlank { it.options.first() }) } } }
    fun valueOf(field: AdminField): String = if (field.options.isNotEmpty()) picks[field.key].orEmpty() else states.getValue(field.key).text.toString()
    val complete = current.fields.all { !it.required || valueOf(it).isNotBlank() }
    Dialog(
        visible = form != null,
        onDismissRequest = onDismiss,
        title = current.title,
        message = current.message,
        actions = {
            LunaHermesActions(alignment = Alignment.End) {
                Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(
                    current.confirm,
                    onClick = {
                        val values = current.fields.associate { it.key to valueOf(it).let { v -> if (it.password) v else v.trim() } }
                        onDismiss()
                        current.onConfirm(values)
                    },
                    enabled = complete,
                    size = ButtonSize.Small,
                )
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (field in current.fields) {
                if (field.options.isNotEmpty()) {
                    Text(field.label, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (option in field.options) {
                            dev.hermeskotlin.designsystem.components.Chip(option, selected = picks[field.key] == option, onClick = { picks[field.key] = option })
                        }
                    }
                } else {
                    dev.hermeskotlin.designsystem.components.TextField(
                        state = states.getValue(field.key),
                        label = field.label,
                        placeholder = field.placeholder,
                        supportingText = field.supporting,
                        password = field.password,
                        singleLine = !field.multiline,
                        maxLines = if (field.multiline) 6 else 1,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false),
                    )
                }
            }
        }
    }
}

/** Holds the one form a page may have open. */
class AdminFormState {
    var form by mutableStateOf<AdminForm?>(null)
        private set

    fun open(form: AdminForm) {
        this.form = form
    }

    fun dismiss() {
        form = null
    }
}

@Composable
internal fun rememberAdminForm(): AdminFormState = remember { AdminFormState() }

/** Bytes as "1.2 GB". */
internal fun bytesText(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val rounded = if (value >= 10 || unit == 0) value.toLong().toString() else ((value * 10).toLong() / 10.0).toString()
    return "$rounded ${units[unit]}"
}
