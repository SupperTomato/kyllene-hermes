package dev.hermeskotlin.ui.connect

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.PlugZap
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.title as titleStyle
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Luna's first run: the welcome, then Connect, sign-in and a first Talk, as three steps. Only a fresh start sets it
 * (Get started on the welcome), and only in memory: a sign-in that ran out, a gateway added later or one switched to
 * goes on as it always has, straight to the chats.
 */
internal object LunaFirstRun {
    /** True from Get started until the user leaves the last step. */
    var active by mutableStateOf(false)

    /** The first run's three steps. */
    const val STEPS = 3
}

/**
 * A first-run or connection page: the sky behind it, a column at most 560dp wide that scrolls (with the keyboard
 * kept clear), cards 12dp in from the edge and titles 24. [topBar] sits above the scrolling part.
 */
@Composable
internal fun LunaOnboardingPage(
    stars: Boolean = false,
    /** At least the screen's height, so `Spacer(Modifier.weight(1f))` can push what follows to the bottom. */
    fill: Boolean = false,
    scroll: ScrollState = rememberScrollState(),
    topBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .skyBackground(stars)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight()) {
            topBar?.invoke()
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val viewport = maxHeight
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(scroll)
                        .then(if (fill) Modifier.heightIn(min = viewport) else Modifier)
                        // Room at the end for the last button's glow.
                        .padding(start = 12.dp, end = 12.dp, top = if (topBar == null) 28.dp else 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    content = content,
                )
            }
        }
        VerticalScrollbar(scroll, Modifier.align(Alignment.TopEnd).fillMaxHeight().padding(vertical = 2.dp, horizontal = 1.dp))
    }
}

/** A page's title in Sora and the line under it, 24dp from the screen's edge. */
@Composable
internal fun LunaOnboardingHeading(titleText: String, detail: String?, centred: Boolean = false, large: Boolean = false) {
    val align = if (centred) TextAlign.Center else TextAlign.Start
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(
            titleText,
            style = Theme[typography][if (large) dev.hermeskotlin.designsystem.display else titleStyle],
            color = Theme[colors][textColor],
            textAlign = align,
            modifier = Modifier.semantics { heading() },
        )
        if (detail != null) Text(detail, style = Theme[typography][body], color = Theme[colors][textSecondary], textAlign = align)
    }
}

/**
 * Where the first run is: three short bars, gold up to [step], and "Step 2 of 3 · Sign in" over them in the
 * eyebrow's gold.
 */
@Composable
internal fun LunaFirstRunSteps(step: Int, name: String) {
    val done = Theme[colors][accent]
    val todo = Theme[colors][surface3]
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(Res.string.luna_onb_step_of, step, LunaFirstRun.STEPS, name),
            style = Theme[typography][eyebrow],
            color = Theme[colors][accentText],
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 1..LunaFirstRun.STEPS) {
                Box(Modifier.weight(1f).height(4.dp).background(if (i <= step) done else todo, CircleShape))
            }
        }
    }
}

/** A group's label over its card: sentence case, level with the titles. */
@Composable
internal fun LunaOnboardingLabel(words: String) {
    Text(
        words,
        style = Theme[typography][label],
        color = Theme[colors][textTertiary],
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 12.dp, bottom = 0.dp).semantics { heading() },
    )
}

/** A group's label and its glass card, 8dp apart. */
@Composable
internal fun LunaOnboardingGroup(labelText: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (labelText != null) LunaOnboardingLabel(labelText)
        Surface(Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth(), content = content) }
    }
}

/**
 * One row of a card: a round tinted icon, a title and an optional line under it, then [trailing] or, when it opens
 * something, a chevron. [expanded] makes it a disclosure row (the chevron turns, and says so to screen readers).
 */
@Composable
internal fun LunaOnboardingRow(
    icon: ImageVector,
    tint: Color,
    titleText: String,
    detail: String? = null,
    onClick: (() -> Unit)? = null,
    expanded: Boolean? = null,
    detailMono: Boolean = false,
    /** A switch's row: the switch at its end, and the whole row turns it. */
    toggled: Boolean? = null,
    onToggle: (Boolean) -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
) {
    val state = expanded?.let { stringResource(if (it) Res.string.app_expanded else Res.string.app_collapsed) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(
                when {
                    toggled != null -> Modifier.handCursor().toggleable(toggled, role = Role.Switch, onValueChange = onToggle)
                    onClick != null -> Modifier.handCursor().clickable(role = Role.Button, onClick = onClick)
                    else -> Modifier
                },
            )
            .then(if (state != null) Modifier.semantics { stateDescription = state } else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(icon, tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titleText, style = Theme[typography][body], color = Theme[colors][textColor])
            if (detail != null) {
                Text(
                    detail,
                    style = Theme[typography][if (detailMono) code else bodySmall],
                    color = Theme[colors][textTertiary],
                )
            }
        }
        when {
            toggled != null -> Switch(toggled)
            trailing != null -> trailing()
            expanded != null -> UnstyledIcon(
                if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = Theme[colors][textTertiary],
                modifier = Modifier.size(18.dp),
            )
            onClick != null -> UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
        }
    }
}

/** A notice over a page (a sign-in that ran out): a glass card with a tinted icon, so it reads as news, not as body text. */
@Composable
internal fun LunaOnboardingNotice(icon: ImageVector, tint: Color, message: String) {
    Surface(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TintedIcon(icon, tint)
            Text(message, style = Theme[typography][body], color = Theme[colors][textColor], modifier = Modifier.weight(1f))
        }
    }
}

/** A hairline between a card's rows, inset to where their text starts. */
@Composable
internal fun LunaOnboardingDivider(inset: Boolean = true) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = if (inset) 62.dp else 0.dp)
            .height(1.dp)
            .background(Theme[colors][stroke]),
    )
}

/** What a disclosure row opens, under it inside the card: 24dp from the screen's edge, as the card's text is. */
@Composable
internal fun LunaOnboardingOpened(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** The seven tints, by what they mean on these pages. */
internal object LunaOnbTint {
    val connect: Color @Composable get() = Theme[colors][tintPeriwinkle]
    val key: Color @Composable get() = Theme[colors][tintAmber]
    val voice: Color @Composable get() = Theme[colors][tintMint]
    val chat: Color @Composable get() = Theme[colors][tintLilac]
    val inbox: Color @Composable get() = Theme[colors][tintRose]
    val network: Color @Composable get() = Theme[colors][tintSky]
    val plain: Color @Composable get() = Theme[colors][tintSilver]
}

/**
 * The welcome: the night sky with its stars, a full moon, Luna's line, the three steps ahead and Get started.
 * [onRestore] brings back a backup instead, where the page offers one.
 */
@Composable
internal fun LunaWelcomeView(onStart: () -> Unit, onRestore: (() -> Unit)?) {
    LunaOnboardingPage(stars = true, fill = true) {
        Spacer(Modifier.weight(0.6f))
        Box(Modifier.fillMaxWidth().padding(vertical = 56.dp), contentAlignment = Alignment.Center) {
            MoonOrb(160.dp, MoonOrbState.Listening(0.3f), contentDescription = stringResource(Res.string.luna_onb_moon))
        }
        LunaOnboardingHeading(
            stringResource(Res.string.luna_onb_welcome_title),
            stringResource(Res.string.luna_onb_welcome_line),
            centred = true,
            large = true,
        )
        Spacer(Modifier.weight(1f))
        LunaWelcomeSteps()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                text = stringResource(Res.string.luna_onb_welcome_start),
                onClick = onStart,
                trailingIcon = Lucide.ArrowRight,
                size = ButtonSize.Large,
                modifier = Modifier.fillMaxWidth(),
            )
            if (onRestore != null) {
                Button(
                    text = stringResource(Res.string.luna_onb_welcome_restore),
                    onClick = onRestore,
                    variant = ButtonVariant.Ghost,
                    leadingIcon = Lucide.Download,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** The three steps ahead, side by side on one glass card: a tinted icon and a word each, "Three short steps" over it. */
@Composable
private fun LunaWelcomeSteps() {
    val steps = listOf(
        Triple(Lucide.PlugZap, LunaOnbTint.connect, stringResource(Res.string.luna_onb_step_connect)),
        Triple(Lucide.KeyRound, LunaOnbTint.key, stringResource(Res.string.luna_onb_step_signin)),
        Triple(Lucide.AudioLines, LunaOnbTint.voice, stringResource(Res.string.luna_onb_step_try)),
    )
    LunaOnboardingGroup(stringResource(Res.string.luna_onb_welcome_steps)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp)) {
            for ((icon, tint, words) in steps) {
                Column(
                    Modifier.weight(1f).semantics(mergeDescendants = true) {},
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TintedIcon(icon, tint, size = TintedIconSize.Large)
                    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][textColor], textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/**
 * The first run's last step, once signed in to [host]: the moon listening, what Hermes can do, and Try Talk, which
 * opens the chats and starts a voice chat there. Go to my chats (or Back) opens them without one.
 */
@Composable
internal fun LunaTryView(host: String, onTalk: () -> Unit, onChats: () -> Unit) {
    PlatformBackHandler(enabled = true) { onChats() }
    LunaOnboardingPage(stars = true, fill = true) {
        LunaFirstRunSteps(3, stringResource(Res.string.luna_onb_step_try))
        Box(Modifier.fillMaxWidth().padding(vertical = 30.dp), contentAlignment = Alignment.Center) {
            MoonOrb(96.dp, MoonOrbState.Listening(0.6f), contentDescription = stringResource(Res.string.luna_onb_moon))
        }
        LunaOnboardingHeading(
            stringResource(Res.string.luna_onb_try_title),
            stringResource(Res.string.luna_onb_try_detail, host),
            centred = true,
            large = true,
        )
        LunaOnboardingGroup(null) {
            LunaOnboardingRow(Lucide.AudioLines, LunaOnbTint.voice, stringResource(Res.string.luna_onb_try_talk_title), stringResource(Res.string.luna_onb_try_talk_detail))
            LunaOnboardingDivider()
            LunaOnboardingRow(Lucide.MessageCircle, LunaOnbTint.chat, stringResource(Res.string.luna_onb_try_chat_title), stringResource(Res.string.luna_onb_try_chat_detail))
            LunaOnboardingDivider()
            LunaOnboardingRow(Lucide.CalendarClock, LunaOnbTint.key, stringResource(Res.string.luna_onb_try_tasks_title), stringResource(Res.string.luna_onb_try_tasks_detail))
            LunaOnboardingDivider()
            LunaOnboardingRow(Lucide.Inbox, LunaOnbTint.inbox, stringResource(Res.string.luna_onb_try_inbox_title), stringResource(Res.string.luna_onb_try_inbox_detail))
        }
        Text(
            stringResource(Res.string.luna_onb_try_hint),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                text = stringResource(Res.string.luna_onb_try_talk),
                onClick = onTalk,
                leadingIcon = Lucide.AudioLines,
                size = ButtonSize.Large,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                text = stringResource(Res.string.luna_onb_try_chats),
                onClick = onChats,
                variant = ButtonVariant.Ghost,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
