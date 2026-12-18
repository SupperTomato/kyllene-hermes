package dev.hermeskotlin.ui.automation

import androidx.compose.foundation.layout.heightIn
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.TintedIconSize
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.tintLilac
import dev.hermeskotlin.designsystem.surfaceElevated

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircleQuestion
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.PenLine
import com.composables.icons.lucide.Reply
import com.composables.icons.lucide.SpellCheck
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.components.ProvideAppWords
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * What "Ask Hermes" in another app's text-selection menu does with the selected text (after storm546's
 * hermes-companion-app AskActivity): each but [AskAbout] sends a prompt about it in a new chat at once, the user having
 * picked what to ask; [AskAbout] leaves the text quoted in the composer for a question of their own.
 */
enum class SelectionAction { Explain, Summarise, Translate, Reply, FixGrammar, Rewrite, AskAbout }

/** Whether [this] sends its prompt as soon as it's picked. */
val SelectionAction.sends: Boolean get() = this != SelectionAction.AskAbout

/** Longest selection taken: a whole page selected goes as its first part. */
const val SELECTION_ASK_MAX = 20_000

/**
 * The prompt [action] sends about [selected]: [template] (`%1$s` the selection, `%2$s` [language], the phone's language
 * as it names itself, for Translate). [AskAbout][SelectionAction.AskAbout] quotes the selection for a question below it.
 */
fun selectionPrompt(action: SelectionAction, template: String, selected: String, language: String): String {
    val text = selected.trim().take(SELECTION_ASK_MAX)
    if (action == SelectionAction.AskAbout) return text.lines().joinToString("\n") { "> $it" } + "\n\n"
    // One pass, so a selection that itself holds "%2$s" stays as it was.
    return Regex("%([12])\\\$s").replace(template) { if (it.groupValues[1] == "1") text else language }
}

private fun SelectionAction.label(): StringResource = when (this) {
    SelectionAction.Explain -> Res.string.port2_automation_sel_explain
    SelectionAction.Summarise -> Res.string.port2_automation_sel_summarise
    SelectionAction.Translate -> Res.string.port2_automation_sel_translate
    SelectionAction.Reply -> Res.string.port2_automation_sel_reply
    SelectionAction.FixGrammar -> Res.string.port2_automation_sel_grammar
    SelectionAction.Rewrite -> Res.string.port2_automation_sel_rewrite
    SelectionAction.AskAbout -> Res.string.port2_automation_sel_ask
}

private fun SelectionAction.template(): StringResource? = when (this) {
    SelectionAction.Explain -> Res.string.port2_automation_sel_prompt_explain
    SelectionAction.Summarise -> Res.string.port2_automation_sel_prompt_summarise
    SelectionAction.Translate -> Res.string.port2_automation_sel_prompt_translate
    SelectionAction.Reply -> Res.string.port2_automation_sel_prompt_reply
    SelectionAction.FixGrammar -> Res.string.port2_automation_sel_prompt_grammar
    SelectionAction.Rewrite -> Res.string.port2_automation_sel_prompt_rewrite
    SelectionAction.AskAbout -> null
}

private fun SelectionAction.icon(): ImageVector = when (this) {
    SelectionAction.Explain -> Lucide.Lightbulb
    SelectionAction.Summarise -> Lucide.FileText
    SelectionAction.Translate -> Lucide.Languages
    SelectionAction.Reply -> Lucide.Reply
    SelectionAction.FixGrammar -> Lucide.SpellCheck
    SelectionAction.Rewrite -> Lucide.PenLine
    SelectionAction.AskAbout -> Lucide.MessageCircleQuestion
}

/**
 * The picker over the app the text was selected in: the selection, and what to ask about it. [onPick] gets the prompt
 * and whether it sends at once; tapping outside the card closes it.
 */
@Composable
fun SelectionAskSheet(selected: String, language: String, onPick: (prompt: String, send: Boolean) -> Unit, onDismiss: () -> Unit) {
    AutomationThemed { SelectionAskCard(selected, language, onPick, onDismiss) }
}

/** [SelectionAskSheet] inside a theme already given (snapshots give theirs). */
@Composable
internal fun SelectionAskCard(selected: String, language: String, onPick: (prompt: String, send: Boolean) -> Unit, onDismiss: () -> Unit) {
    run {
        // The words for each action, read now: a tap's handler can't read resources.
        val labels = SelectionAction.entries.associateWith { stringResource(it.label()) }
        val templates = SelectionAction.entries.associateWith { action -> action.template()?.let { stringResource(it) }.orEmpty() }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.18f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .navigationBarsPadding()
                    .padding(12.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .glass(RoundedCornerShape(28.dp), Theme[colors][surfaceElevated], floating = true)
                    .clip(RoundedCornerShape(28.dp))
                    // Taps on the card stay on it.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    stringResource(Res.string.port2_automation_sel_title),
                    style = Theme[typography][title],
                    color = Theme[colors][text],
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Text(
                    selected.trim(),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 8.dp),
                )
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (action in SelectionAction.entries) {
                        SelectionActionRow(action.icon(), labels.getValue(action)) {
                            onPick(selectionPrompt(action, templates.getValue(action), selected, language), action.sends)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(icon, Theme[colors][tintLilac], size = TintedIconSize.Medium)
        Text(label, style = Theme[typography][body], color = Theme[colors][text])
    }
}

/**
 * Herald's theme for a window of its own over another app (the selection picker, the ask bar's host): the app's
 * light or dark look, accent and text size, whatever the app behind looks like. Nothing until the settings are read.
 */
@Composable
internal fun AutomationThemed(content: @Composable () -> Unit) {
    val settings = org.koin.compose.koinInject<SettingsStore>().settings.collectAsState().value ?: return
    AutomationThemed(settings, content)
}

/** [AutomationThemed] with [settings] given, for previews and snapshots. */
@Composable
internal fun AutomationThemed(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val scheme = if (!dark) dev.hermeskotlin.ui.lunaLightScheme(settings) else dev.hermeskotlin.ui.darkStyleScheme(settings)
    val density = LocalDensity.current
    val palette = dev.hermeskotlin.ui.rememberAppAccent(settings.accent)
    hermesTheme(palette)(scheme) {
        CompositionLocalProvider(
            LocalAccentPalette provides palette,
            LocalAppSettings provides settings,
            LocalCodeWrap provides settings.wrapCode,
            LocalGlow provides settings.glow,
            LocalDensity provides Density(density.density, density.fontScale * settings.textSize.scale),
        ) {
            ProvideAppWords { content() }
        }
    }
}
