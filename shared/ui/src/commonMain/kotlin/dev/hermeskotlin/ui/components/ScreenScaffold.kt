package dev.hermeskotlin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.VerticalScrollbar
import dev.hermeskotlin.designsystem.components.halo
import dev.hermeskotlin.designsystem.display
import dev.hermeskotlin.designsystem.strokeStrong
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.chat.AppMark
import dev.hermeskotlin.ui.clearOfWindowControls
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.windowControlsHeight
import org.jetbrains.compose.resources.stringResource
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textSecondary as textSecondaryColor

/**
 * A page on Luna's sky, inset-aware, with the design's top bar when it has a [title] or [onBack]: Back, the title in
 * Sora, the page's [actions] and an optional search ([onSearch] puts a search button in the bar; [search] puts a field
 * under it, with [searchPlaceholder]). [titleMaxLines] lets longer page names wrap at large text sizes.
 *
 * With a bar, [content] runs at the card edge (12dp from the screen's sides: give section labels 12dp more, so they
 * line up with the title at 24dp) and scrolls. With [scrollable] false it gets the whole width and the rest of the
 * height, for a page that scrolls a lazy list itself (give it 12dp content padding) or shows a state (EmptyState,
 * ListSkeleton and ReportSkeleton pad themselves). Without one it is the centred single column of the onboarding-style screens, at 24dp.
 */
@Composable
fun ScreenScaffold(
    title: String? = null,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    onSearch: (() -> Unit)? = null,
    search: TextFieldState? = null,
    searchPlaceholder: String = "",
    scrollable: Boolean = true,
    titleMaxLines: Int = 1,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bar = title != null || onBack != null
    Box(
        modifier
            .fillMaxSize()
            .background(Theme[colors][background])
            .halo()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val scroll = rememberScrollState()
        if (bar) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                LunaTopBar(title.orEmpty(), onBack = onBack, actions = actions, onSearch = onSearch, titleMaxLines = titleMaxLines)
                if (search != null) {
                    ScreenSearchField(search, searchPlaceholder, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp))
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier)
                        .then(if (scrollable) Modifier.padding(start = 12.dp, end = 12.dp, bottom = 32.dp) else Modifier),
                    content = content,
                )
            }
        } else {
            Column(
                Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    // Room at the end for a last button's glow, which reaches about 24dp below it.
                    .padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                content = content,
            )
        }
        // The desktop's scrollbar at the window's edge, below its buttons; a phone's thin thumb while it scrolls.
        if (scrollable) {
            VerticalScrollbar(
                scroll,
                Modifier.align(Alignment.TopEnd).fillMaxHeight().padding(top = windowControlsHeight() + 4.dp, bottom = 4.dp, end = 2.dp),
            )
        }
    }
}

/**
 * A page's top bar in Luna's design (as Settings' pages have): Back when there's [onBack], the [title] in Sora, the
 * page's [actions], and a search button when there's [onSearch]. Without Back the title starts at the 24dp edge.
 */
@Composable
fun LunaTopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    onSearch: (() -> Unit)? = null,
    titleMaxLines: Int = 1,
) {
    Row(
        modifier.fillMaxWidth().clearOfWindowControls().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(Lucide.ArrowLeft, contentDescription = stringResource(Res.string.common_back), onClick = onBack, tint = Theme[colors][textSecondaryColor])
        } else {
            Spacer(Modifier.width(20.dp).height(48.dp))
        }
        Text(
            title,
            style = Theme[typography][dev.hermeskotlin.designsystem.title],
            color = Theme[colors][textColor],
            maxLines = titleMaxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
        )
        actions()
        if (onSearch != null) {
            IconButton(Lucide.Search, contentDescription = stringResource(Res.string.luna_polish_search), onClick = onSearch, tint = Theme[colors][textSecondaryColor])
        }
    }
}

/** The page's search field under its bar: the keyboard's Search key puts the keyboard away to see the matches. */
@Composable
private fun ScreenSearchField(state: TextFieldState, placeholder: String, modifier: Modifier) {
    val focus = LocalFocusManager.current
    TextField(
        state = state,
        placeholder = placeholder,
        leadingIcon = Lucide.Search,
        clearable = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { focus.clearFocus() },
        modifier = modifier,
    )
}

/**
 * The screen's mark, a large title and a line on what to do. The mark is [icon] on a ringed tile, or the app's
 * own mark, glowing, when there's no icon: the welcome screen.
 */
@Composable
fun ScreenHeader(icon: ImageVector?, title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (icon == null) {
            AppMark(56.dp)
        } else {
            val shape = RoundedCornerShape(16.dp)
            Box(
                Modifier
                    .size(56.dp)
                    .background(Theme[colors][surface2], shape)
                    .border(1.dp, Theme[colors][strokeStrong], shape),
                contentAlignment = Alignment.Center,
            ) {
                UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = Theme[typography][display], color = Theme[colors][textColor], modifier = Modifier.semantics { heading() })
        Text(subtitle, style = Theme[typography][body].copy(fontSize = 14.5.sp, lineHeight = 22.sp), color = Theme[colors][textSecondaryColor])
    }
}

/** How far a page's content sits from the screen's side under a [ScreenScaffold] bar: the card edge. */
val ScreenScaffoldEdge: Dp = 12.dp
