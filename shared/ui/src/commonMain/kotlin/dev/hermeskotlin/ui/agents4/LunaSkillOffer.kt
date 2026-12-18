package dev.hermeskotlin.ui.agents4

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.GraduationCap
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.agents4.LunaSkill
import dev.hermeskotlin.core.agents4.LunaSkillState
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.AdminAsk
import dev.hermeskotlin.ui.admin.AdminConfirmDialog
import dev.hermeskotlin.ui.admin.rememberAdminConfirm
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.InfoRow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

@Composable
private fun rememberLunaSkill(): LunaSkill? = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<LunaSkill>() }.getOrNull() }

/** The offer's progress: still to answer, being installed, or what came of it. */
internal sealed interface LunaSkillOfferStep {
    data object Hidden : LunaSkillOfferStep
    data object Asking : LunaSkillOfferStep
    data object Installing : LunaSkillOfferStep
    data object Added : LunaSkillOfferStep
    data class Failed(val why: String) : LunaSkillOfferStep
}

/**
 * The one-time offer on the Skills page (skilltools/SkillToolsPages.kt): shown while this gateway has no Luna skill and
 * the offer was never answered here. "Add the skill" installs it through the skill-writing route; "Not now" and a
 * finished install both mark it answered, so it never comes back. Settings › About Luna can still add it later.
 */
@Composable
fun LunaSkillOfferCard(gateway: GatewayUrl) {
    val skill = rememberLunaSkill() ?: return
    var step by remember(gateway) { mutableStateOf<LunaSkillOfferStep>(LunaSkillOfferStep.Hidden) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(gateway) {
        if (skill.offered(gateway)) return@LaunchedEffect
        when (skill.state(gateway)) {
            LunaSkillState.Missing -> step = LunaSkillOfferStep.Asking
            // Already there (another device added it): nothing to offer, and nothing to ask again.
            LunaSkillState.Installed, LunaSkillState.Outdated -> skill.markOffered(gateway, accepted = true)
            LunaSkillState.Unknown -> Unit
        }
    }
    LunaSkillOfferCardView(
        step,
        onAdd = {
            step = LunaSkillOfferStep.Installing
            scope.launch {
                step = when (val done = skill.install(gateway)) {
                    is ApiResult.Success -> LunaSkillOfferStep.Added.also { skill.markOffered(gateway, accepted = true) }
                    is ApiResult.Failed -> LunaSkillOfferStep.Failed(done.message)
                    is ApiResult.Unavailable -> LunaSkillOfferStep.Failed(done.message)
                    else -> LunaSkillOfferStep.Failed("")
                }
            }
        },
        onNotNow = {
            step = LunaSkillOfferStep.Hidden
            scope.launch { skill.markOffered(gateway, accepted = false) }
        },
        onClose = { step = LunaSkillOfferStep.Hidden },
    )
}

/** The card as drawn, for snapshots too. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LunaSkillOfferCardView(step: LunaSkillOfferStep, onAdd: () -> Unit, onNotNow: () -> Unit, onClose: () -> Unit) {
    if (step == LunaSkillOfferStep.Hidden) return
    var reading by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        Modifier.fillMaxWidth().glass(shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(Lucide.Moon, Theme[colors][tintLilac], size = TintedIconSize.Medium)
            Text(
                stringResource(Res.string.ag4_skill_offer_title),
                style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][text],
                modifier = Modifier.weight(1f),
            )
        }
        when (step) {
            LunaSkillOfferStep.Added -> Text(stringResource(Res.string.ag4_skill_added), style = Theme[typography][bodySmall], color = Theme[colors][success])
            is LunaSkillOfferStep.Failed -> Text(
                stringResource(Res.string.ag4_skill_failed, step.why),
                style = Theme[typography][bodySmall],
                color = Theme[colors][danger],
            )
            else -> Text(stringResource(Res.string.ag4_skill_offer_body), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        if (reading) LunaSkillText()
        // Wraps on a narrow screen (the cover display) rather than squeeze a label onto two lines.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (step) {
                LunaSkillOfferStep.Added -> Button(stringResource(Res.string.ag4_done), onClick = onClose, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                else -> {
                    Button(
                        stringResource(if (reading) Res.string.ag4_skill_hide_text else Res.string.ag4_skill_read),
                        onClick = { reading = !reading },
                        variant = ButtonVariant.Ghost,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.BookOpen,
                    )
                    Button(stringResource(Res.string.ag4_skill_not_now), onClick = onNotNow, variant = ButtonVariant.Ghost, size = ButtonSize.Small, enabled = step != LunaSkillOfferStep.Installing)
                    Button(
                        stringResource(Res.string.ag4_skill_add),
                        onClick = onAdd,
                        variant = ButtonVariant.Primary,
                        size = ButtonSize.Small,
                        loading = step == LunaSkillOfferStep.Installing,
                        enabled = step != LunaSkillOfferStep.Installing,
                    )
                }
            }
        }
    }
}

/** The skill's own words, as they would go to the gateway. */
@Composable
private fun ColumnScope.LunaSkillText() {
    Text(
        LunaSkill.TEXT,
        style = Theme[typography][code].copy(fontSize = 11.5.sp, lineHeight = 16.sp),
        color = Theme[colors][textSecondary],
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .verticalScroll(rememberScrollState())
            .horizontalScroll(rememberScrollState()),
    )
}

/**
 * Settings › About Luna: whether this gateway's Hermes has the Luna skill, and Add it (asked first) when it hasn't.
 * Read once as the page opens; hidden without a connection or Koin (the settings' own tests).
 */
@Composable
internal fun LunaSkillSettingsRows() {
    val skill = rememberLunaSkill() ?: return
    val connection = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GatewayConnection>() }.getOrNull() } ?: return
    val state by connection.state.collectAsState()
    val gateway = (state as? ConnectionState.Connected)?.gateway ?: return
    Divider()
    var known by remember(gateway) { mutableStateOf(LunaSkillState.Unknown) }
    var note by remember(gateway) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(gateway) { known = skill.state(gateway) }
    val confirm = rememberAdminConfirm()
    val title = stringResource(Res.string.ag4_skill_settings_title)
    val ask = AdminAsk(title, stringResource(Res.string.ag4_skill_offer_body), stringResource(Res.string.ag4_skill_add)) {
        scope.launch {
            when (val done = skill.install(gateway)) {
                is ApiResult.Success -> {
                    known = LunaSkillState.Installed
                    skill.markOffered(gateway, accepted = true)
                }
                is ApiResult.Failed -> note = done.message
                is ApiResult.Unavailable -> note = done.message
                else -> Unit
            }
        }
    }
    InfoRow(
        title,
        when (known) {
            LunaSkillState.Installed -> stringResource(Res.string.ag4_skill_settings_on)
            LunaSkillState.Outdated -> stringResource(Res.string.ag4_skill_settings_older)
            LunaSkillState.Missing -> stringResource(Res.string.ag4_skill_settings_off)
            LunaSkillState.Unknown -> stringResource(Res.string.ag4_skill_settings_unknown)
        },
        alert = note?.let { stringResource(Res.string.ag4_skill_failed, it) },
    )
    if (known == LunaSkillState.Missing) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.End) {
            Button(stringResource(Res.string.ag4_skill_add), onClick = { confirm.ask(ask) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.GraduationCap)
        }
    }
    AdminConfirmDialog(confirm)
}
