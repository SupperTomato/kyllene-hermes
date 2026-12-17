package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareText
import com.composables.icons.lucide.Quote
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Markdown3LinkRule
import dev.hermeskotlin.core.settings.Markdown3RevealSpeed
import dev.hermeskotlin.core.settings.Markdown3Settings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chat, how replies are drawn (round 3, markdown3): smooth streaming, footnote and reply chips, Obsidian
 * links and their vault, the user's own auto-link rules, and Markdown in the user's own messages. Each row starts with
 * its divider.
 */
@Composable
internal fun Markdown3SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val m = settings.markdown3
    fun set(change: (Markdown3Settings) -> Markdown3Settings) = onUpdate { it.copy(markdown3 = change(it.markdown3)) }

    val speedTitle = stringResource(Res.string.markdown3_settings_reveal)
    val speedDetail = stringResource(Res.string.markdown3_settings_reveal_detail)
    if (settingShown(speedTitle, speedDetail)) {
        Divider()
        Field(speedTitle, speedDetail) {
            val labels = mapOf(
                Markdown3RevealSpeed.Off to stringResource(Res.string.markdown3_settings_reveal_off),
                Markdown3RevealSpeed.Slow to stringResource(Res.string.markdown3_settings_reveal_slow),
                Markdown3RevealSpeed.Standard to stringResource(Res.string.markdown3_settings_reveal_standard),
                Markdown3RevealSpeed.Fast to stringResource(Res.string.markdown3_settings_reveal_fast),
            )
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Markdown3RevealSpeed.entries.forEach { speed ->
                    Chip(text = labels.getValue(speed), selected = m.revealSpeed == speed, onClick = { set { it.copy(revealSpeed = speed) } })
                }
            }
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.markdown3_settings_footnotes),
        detail = stringResource(Res.string.markdown3_settings_footnotes_detail),
        checked = m.footnoteChips,
        onCheckedChange = { on -> set { it.copy(footnoteChips = on) } },
        icon = Lucide.Quote,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.markdown3_settings_reply_chips),
        detail = stringResource(Res.string.markdown3_settings_reply_chips_detail),
        checked = m.replyChips,
        onCheckedChange = { on -> set { it.copy(replyChips = on) } },
        icon = Lucide.ShieldCheck,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.markdown3_settings_prompts),
        detail = stringResource(Res.string.markdown3_settings_prompts_detail),
        checked = m.markdownInPrompts,
        onCheckedChange = { on -> set { it.copy(markdownInPrompts = on) } },
        icon = Lucide.MessageSquareText,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.markdown3_settings_obsidian),
        detail = stringResource(Res.string.markdown3_settings_obsidian_detail),
        checked = m.obsidianLinks,
        onCheckedChange = { on -> set { it.copy(obsidianLinks = on) } },
        icon = Lucide.BookOpen,
    )
    val vaultTitle = stringResource(Res.string.markdown3_settings_vault)
    val vaultDetail = stringResource(Res.string.markdown3_settings_vault_detail)
    if (m.obsidianLinks && settingShown(vaultTitle, vaultDetail)) {
        Divider()
        Field(vaultTitle, vaultDetail) {
            val typed = remember { TextFieldState(m.obsidianVault) }
            LaunchedEffect(typed) {
                @OptIn(kotlinx.coroutines.FlowPreview::class)
                snapshotFlow { typed.text.toString() }.drop(1).debounce(600).collect { vault -> set { it.copy(obsidianVault = vault.trim()) } }
            }
            TextField(state = typed, placeholder = stringResource(Res.string.markdown3_settings_vault_placeholder))
        }
    }
    val rulesTitle = stringResource(Res.string.markdown3_settings_rules)
    val rulesDetail = stringResource(Res.string.markdown3_settings_rules_detail)
    if (settingShown(rulesTitle, rulesDetail)) {
        Divider()
        Field(rulesTitle, rulesDetail) { LinkRules(m.autoLinkRules) { rules -> set { it.copy(autoLinkRules = rules) } } }
    }
}

/** The rules listed, each with its remove button, and a pattern and address to add one. */
@Composable
private fun LinkRules(rules: List<Markdown3LinkRule>, onChange: (List<Markdown3LinkRule>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val removeLabel = stringResource(Res.string.markdown3_settings_rule_remove)
        rules.forEachIndexed { index, rule ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(rule.pattern, style = Theme[typography][code], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(rule.url, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(Lucide.X, contentDescription = removeLabel, onClick = { onChange(rules.filterIndexed { i, _ -> i != index }) })
            }
        }
        val pattern = remember { TextFieldState() }
        val address = remember { TextFieldState() }
        val patternText = pattern.text.toString()
        val addressText = address.text.toString()
        val problem = markdown3RuleProblem(patternText, addressText)
        TextField(state = pattern, placeholder = stringResource(Res.string.markdown3_settings_rule_pattern))
        TextField(
            state = address,
            placeholder = stringResource(Res.string.markdown3_settings_rule_url),
            error = when (problem) {
                Markdown3RuleProblem.Pattern -> stringResource(Res.string.markdown3_settings_rule_bad_pattern)
                Markdown3RuleProblem.Address -> stringResource(Res.string.markdown3_settings_rule_bad_url)
                else -> null
            }.takeIf { patternText.isNotEmpty() && addressText.isNotEmpty() },
        )
        Button(
            stringResource(Res.string.markdown3_settings_rule_add),
            onClick = {
                onChange(rules + Markdown3LinkRule(patternText, addressText.trim()))
                pattern.clearText()
                address.clearText()
            },
            enabled = problem == null,
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
        )
    }
}

internal enum class Markdown3RuleProblem { Empty, Pattern, Address }

/** What's wrong with a rule about to be added, or null when it can be: a pattern that compiles, an `https://` address. */
internal fun markdown3RuleProblem(pattern: String, url: String): Markdown3RuleProblem? = when {
    pattern.isEmpty() || url.isBlank() -> Markdown3RuleProblem.Empty
    runCatching { Regex(pattern) }.isFailure || Regex(pattern).matches("") -> Markdown3RuleProblem.Pattern
    !url.trim().startsWith("https://") || url.trim().length <= "https://".length -> Markdown3RuleProblem.Address
    else -> null
}
