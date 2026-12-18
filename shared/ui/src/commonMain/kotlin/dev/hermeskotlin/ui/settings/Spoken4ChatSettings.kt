package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Spoken4PrefixRule
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Spoken4ChatSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val prefs = settings.spoken4
    Divider()
    SwitchRow(stringResource(Res.string.spoken4_stop_title), stringResource(Res.string.spoken4_stop_detail),
        prefs.stopHold, { on -> onUpdate { it.copy(spoken4 = it.spoken4.copy(stopHold = on)) } })
    Divider()
    SwitchRow(stringResource(Res.string.spoken4_ahead_title), stringResource(Res.string.spoken4_ahead_detail),
        prefs.goAhead, { on -> onUpdate { it.copy(spoken4 = it.spoken4.copy(goAhead = on)) } })
    Divider()
    var editing by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.spoken4_prefix_title), style = Theme[typography][body])
        Text(stringResource(Res.string.spoken4_prefix_detail), style = Theme[typography][bodySmall])
        prefs.prefixRules.forEachIndexed { index, rule ->
            LunaValueRow(rule.trigger, listOf(rule.bot, rule.model, rule.text).filter { it.isNotBlank() }.joinToString(" · "),
                stringResource(Res.string.spoken4_prefix_edit), { editing = index })
        }
        if (editing == null && prefs.prefixRules.size < 20) Button(stringResource(Res.string.spoken4_prefix_add), { editing = -1 })
        editing?.let { index ->
            key(index) {
                Spoken4RuleEditor(prefs.prefixRules.getOrNull(index), cancel = { editing = null }, save = { rule ->
                    onUpdate { app ->
                        val rules = app.spoken4.prefixRules.toMutableList()
                        if (index < 0 && rule != null && rules.size < 20) rules.add(rule)
                        else if (index in rules.indices) {
                            if (rule == null) rules.removeAt(index) else rules[index] = rule
                        }
                        app.copy(spoken4 = app.spoken4.copy(prefixRules = rules))
                    }
                    editing = null
                })
            }
        }
    }
}

@Composable
internal fun Spoken4RuleEditor(rule: Spoken4PrefixRule?, cancel: () -> Unit, save: (Spoken4PrefixRule?) -> Unit) {
    val window = LocalWindowInfo.current.containerSize
    val height = with(LocalDensity.current) { window.height.toDp() }
    val formHeight = if (height >= 600.dp) 480.dp else 176.dp
    val trigger = rememberTextFieldState(rule?.trigger.orEmpty())
    val words = rememberTextFieldState(rule?.text.orEmpty())
    val bot = rememberTextFieldState(rule?.bot.orEmpty())
    val model = rememberTextFieldState(rule?.model.orEmpty())
    val provider = rememberTextFieldState(rule?.provider.orEmpty())
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.heightIn(max = formHeight).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(trigger, Modifier.fillMaxWidth(), label = stringResource(Res.string.spoken4_prefix_trigger))
            TextField(words, Modifier.fillMaxWidth(), label = stringResource(Res.string.spoken4_prefix_text))
            TextField(bot, Modifier.fillMaxWidth(), label = stringResource(Res.string.spoken4_prefix_bot))
            TextField(model, Modifier.fillMaxWidth(), label = stringResource(Res.string.spoken4_prefix_model))
            TextField(provider, Modifier.fillMaxWidth(), label = stringResource(Res.string.spoken4_prefix_provider))
        }
        Divider()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(stringResource(Res.string.spoken4_ahead_cancel), cancel, variant = ButtonVariant.Secondary)
            Button(stringResource(Res.string.spoken4_prefix_save), {
                save(Spoken4PrefixRule(trigger.text.toString().trim().take(80), words.text.toString().trim().take(500),
                    model.text.toString().trim().take(150), provider.text.toString().trim().take(80), bot.text.toString().trim().take(100)))
            }, enabled = trigger.text.any { it.isLetterOrDigit() })
        }
        if (rule != null) Button(stringResource(Res.string.spoken4_queue_remove), { save(null) }, variant = ButtonVariant.Danger)
    }
}
