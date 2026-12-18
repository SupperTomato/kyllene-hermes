package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.display
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.clearOfWindowControls
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.windowControlsHeight
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource

/**
 * The Luna look for Settings and the pages it opens: the shared rows take their settings look, tags by their titles,
 * and the row a search result asked for lights up.
 */
@Composable
internal fun LunaSettingsLook(target: LunaSettingsTarget?, content: @Composable () -> Unit) {
    val tags = LunaSettingsTags.entries.associate { (title, tags) -> stringResource(title) to tags }
    CompositionLocalProvider(
        LocalLunaSettingsLook provides true,
        LocalLunaSettingsTags provides tags,
        LocalLunaSettingsTarget provides target,
        content = content,
    )
}

/** Opens a page of its own over Settings, as its row does. */
internal fun lunaOpenOverlay(page: LunaSettingsPage, d: LunaSettingsDeps) {
    when (page) {
        LunaSettingsPage.SidebarPages -> d.onOpenSidebarPages()
        LunaSettingsPage.NotifyMore -> Notify3SettingsNav.open = true
        LunaSettingsPage.Approvals -> dev.hermeskotlin.ui.approvals3.Approvals3Nav.page = dev.hermeskotlin.ui.approvals3.Approvals3Page.Main
        LunaSettingsPage.PhoneTools -> d.onOpenPhoneTools()
        LunaSettingsPage.ConnectedDevices -> d.onOpenConnectedDevices()
        LunaSettingsPage.SensitivePowers -> SensitiveControlNav.open = true
        LunaSettingsPage.Messages4 -> Messages4Nav.open = true
        LunaSettingsPage.PhoneControl4 -> PhoneControl4Nav.open = true
        LunaSettingsPage.Triggers -> EntryAutomation3Nav.open = true
        else -> Unit
    }
}

/**
 * Settings as pages: the root's categories with the search over them, a category's groups or sub-pages, and the
 * search's results. Back climbs the pages, then leaves Settings ([onBack]).
 */
@Composable
internal fun LunaSettingsHost(d: LunaSettingsDeps, nav: LunaSettingsNav, onBack: () -> Unit) {
    PlatformBackHandler(enabled = nav.stack.size > 1) { nav.back() }
    // A found row stays asked for only until it has lit up.
    val target = nav.target
    LaunchedEffect(target) {
        if (target != null) {
            delay(2600)
            if (nav.target == target) nav.target = null
        }
    }
    val search = rememberTextFieldState()
    val query = search.text.toString()
    val open: (LunaSettingsPage) -> Unit = { page -> if (page.overlay) lunaOpenOverlay(page, d) else nav.open(page) }
    val openHit: (LunaSettingsHit) -> Unit = { hit ->
        search.clearText()
        val page = hit.page
        nav.goTo(if (page.overlay) page.parent ?: LunaSettingsPage.Root else page)
        if (page.overlay) lunaOpenOverlay(page, d)
        nav.light(hit.title)
    }
    LunaSettingsLook(nav.target) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Theme[colors][dev.hermeskotlin.designsystem.background])
                .halo()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.TopCenter,
        ) {
            val page = nav.page
            key(page) {
                val scroll = rememberScrollState()
                // New words show their matches from the top.
                LaunchedEffect(search, scroll) { snapshotFlow { search.text.toString() }.drop(1).collect { scroll.scrollTo(0) } }
                Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                    when (page) {
                        LunaSettingsPage.Root -> {
                            LunaRootHeader(onBack)
                            LunaSearchField(search, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp))
                        }
                        LunaSettingsPage.Search -> {
                            LunaPageBar(stringResource(page.titleRes), onBack = { nav.back() }, onSearch = null)
                            val focus = remember { FocusRequester() }
                            LunaSearchField(search, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp).focusRequester(focus))
                            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                        }
                        else -> LunaPageBar(stringResource(page.titleRes), onBack = { nav.back() }, onSearch = { nav.open(LunaSettingsPage.Search) })
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 12.dp, end = 12.dp, bottom = 32.dp)) {
                        val searching = page == LunaSettingsPage.Search || (page == LunaSettingsPage.Root && query.isNotBlank())
                        if (searching) {
                            LunaSearchPane(d, query, openHit)
                        } else if (page == LunaSettingsPage.Root) {
                            LunaSettingsRoot(d, open)
                        } else {
                            CompositionLocalProvider(LocalLunaSettingsPage provides page) {
                                LunaSettingsPageBody(page, d, open)
                            }
                        }
                    }
                }
                // Below the window's buttons, which sit over this corner.
                VerticalScrollbar(
                    scroll,
                    Modifier.align(Alignment.TopEnd).fillMaxHeight().padding(top = windowControlsHeight() + 4.dp, bottom = 4.dp, end = 2.dp),
                )
            }
        }
    }
}

/** The search's results for [query], from the pages drawn unseen beside them. */
@Composable
private fun LunaSearchPane(d: LunaSettingsDeps, query: String, onOpen: (LunaSettingsHit) -> Unit) {
    val recorder = remember { LunaSettingsRecorder() }
    if (query.isNotBlank()) {
        LunaSettingsIndex(recorder, lunaSettingsSearchedPages()) { page -> LunaSettingsPageBody(page, d, onOpen = {}) }
    }
    LunaSettingsResults(query, lunaSettingsSearch(recorder.entries, query), onOpen)
}

/** The pages the search looks through: every page this platform has. */
internal fun lunaSettingsSearchedPages(): List<LunaSettingsPage> =
    LunaSettingsPage.entries.filter { it != LunaSettingsPage.Root && it != LunaSettingsPage.Search && lunaSettingsPageShown(it) }

/** The root's head: Back, then the large title, level with the group labels. */
@Composable
private fun LunaRootHeader(onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth().clearOfWindowControls().padding(start = 4.dp, end = 8.dp, top = 4.dp)) {
            IconButton(Lucide.ArrowLeft, contentDescription = stringResource(Res.string.common_back), onClick = onBack, tint = Theme[colors][textSecondary])
        }
        Text(
            stringResource(Res.string.common_settings),
            style = Theme[typography][display],
            color = Theme[colors][text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp).semantics { heading() },
        )
    }
}

/** A page's top bar: Back, its title, and the search. */
@Composable
internal fun LunaPageBar(title: String, onBack: () -> Unit, onSearch: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clearOfWindowControls().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Lucide.ArrowLeft, contentDescription = stringResource(Res.string.common_back), onClick = onBack, tint = Theme[colors][textSecondary])
        Text(
            title,
            style = Theme[typography][dev.hermeskotlin.designsystem.title],
            color = Theme[colors][text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
        )
        if (onSearch != null) {
            IconButton(Lucide.Search, contentDescription = stringResource(Res.string.luna_settings_search_title), onClick = onSearch, tint = Theme[colors][textSecondary])
        }
    }
}

/** The field the search's words go in. */
@Composable
private fun LunaSearchField(state: TextFieldState, modifier: Modifier) {
    val focus = LocalFocusManager.current
    TextField(
        state = state,
        placeholder = stringResource(Res.string.luna_settings_search_hint),
        leadingIcon = Lucide.Search,
        clearable = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // The list already shows the matches; the keyboard's Search key puts the keyboard away to see them.
        onKeyboardAction = { focus.clearFocus() },
        modifier = modifier,
    )
}
