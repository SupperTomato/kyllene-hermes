package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.border

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.CircleStop
import com.composables.icons.lucide.CornerDownLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.SquareTerminal
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.ConsoleLine
import dev.hermeskotlin.core.admin.ConsoleState
import dev.hermeskotlin.core.admin.GatewayConsole
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.halo
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** The gateway's Hermes Console for this page: opened when the page binds, closed when it goes. */
class ConsoleViewModel(private val console: GatewayConsole, private val diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    val state: StateFlow<ConsoleState> = console.state

    override fun reset() = console.close()

    override fun refresh() {
        val url = gateway ?: return
        diagnostics?.record("console", "opening")
        console.open(viewModelScope, url, profile)
    }

    fun send(line: String) {
        viewModelScope.launch { console.send(line) }
    }

    fun confirm() {
        viewModelScope.launch { console.confirm() }
    }

    fun cancel() {
        viewModelScope.launch { console.cancel() }
    }

    override fun onCleared() {
        console.close()
    }
}

@Composable
internal fun ConsolePage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, model: ConsoleViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    val state by model.state.collectAsStateWithLifecycle()
    val input = rememberTextFieldState()
    val list = rememberLazyListState()
    LaunchedEffect(state.lines.size) { if (state.lines.isNotEmpty()) list.scrollToItem(state.lines.lastIndex) }
    val send = {
        val line = input.text.toString()
        if (line.isNotBlank() && !state.running && state.confirm == null) {
            model.send(line)
            input.clearText()
        }
    }
    Box(
        Modifier.fillMaxSize().background(Theme[colors][background]).halo().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 900.dp).fillMaxSize()) {
            dev.hermeskotlin.ui.admin.LunaHermesBar(stringResource(Res.string.gwadmin_console), onBack = onBack, subtitle = profile) {
                if (state.running) IconButton(Lucide.CircleStop, contentDescription = stringResource(Res.string.gwadmin_console_stop), onClick = model::cancel)
                if (state.phase == ConsoleState.Phase.Closed) IconButton(Lucide.Plug, contentDescription = stringResource(Res.string.gwadmin_console_reconnect), onClick = model::refresh)
            }
            if (state.phase == ConsoleState.Phase.Closed && state.lines.isEmpty() && state.error != null) {
                EmptyState(Lucide.SquareTerminal, stringResource(Res.string.gwadmin_console_closed), state.error.orEmpty(), error = true) {
                    Button(stringResource(Res.string.gwadmin_console_reconnect), onClick = model::refresh, variant = ButtonVariant.Secondary)
                }
                return@Column
            }
            Box(
                // The console's output in the well, as code is.
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)
                    .background(Theme[colors][dev.hermeskotlin.designsystem.well], RoundedCornerShape(Theme[dev.hermeskotlin.designsystem.radii][dev.hermeskotlin.designsystem.radiusMedium]))
                    .border(1.dp, Theme[colors][dev.hermeskotlin.designsystem.stroke], RoundedCornerShape(Theme[dev.hermeskotlin.designsystem.radii][dev.hermeskotlin.designsystem.radiusMedium])),
            ) {
                CopyableOnDesktop {
                    LazyColumn(Modifier.fillMaxSize().padding(12.dp), state = list) {
                        if (state.lines.isEmpty()) {
                            item { Text(stringResource(Res.string.gwadmin_console_intro), style = Theme[typography][code], color = Theme[colors][textTertiary]) }
                        }
                        itemsIndexed(state.lines) { _, line ->
                            Text(
                                line.text.ifEmpty { " " },
                                style = Theme[typography][code],
                                color = when (line.kind) {
                                    ConsoleLine.Kind.Input -> Theme[colors][text]
                                    ConsoleLine.Kind.Error -> Theme[colors][danger]
                                    ConsoleLine.Kind.Info -> Theme[colors][textTertiary]
                                    ConsoleLine.Kind.Output -> Theme[colors][textSecondary]
                                },
                            )
                        }
                    }
                }
            }
            state.error?.takeIf { state.phase == ConsoleState.Phase.Closed }?.let {
                Text(it, style = Theme[typography][code], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    state = input,
                    modifier = Modifier.weight(1f),
                    placeholder = state.prompt + "help",
                    enabled = state.phase == ConsoleState.Phase.Open,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Send),
                    onKeyboardAction = { send() },
                )
                IconButton(
                    Lucide.CornerDownLeft,
                    contentDescription = stringResource(Res.string.gwadmin_console_run),
                    onClick = send,
                    enabled = state.phase == ConsoleState.Phase.Open && !state.running && state.confirm == null,
                )
            }
        }
    }
    // The gateway holds a command that changes something until it's confirmed here.
    val held = state.confirm
    Dialog(
        visible = held != null,
        onDismissRequest = model::cancel,
        title = stringResource(Res.string.gwadmin_console_confirm),
        message = held?.let { "${it.message}\n\n${it.command}" },
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = model::cancel, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.gwadmin_console_run), onClick = model::confirm, size = ButtonSize.Small)
        },
    )
    // Leaving the page closes the console; coming back opens a new one.
    DisposableEffect(model) { onDispose { model.unbind() } }
}
