package dev.hermeskotlin.ui.luna

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3HighContrast
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.ChatView
import dev.hermeskotlin.ui.chat.ModelPickerState
import dev.hermeskotlin.ui.preview.PreviewChatActions
import dev.hermeskotlin.ui.settings.GatewayInfo
import dev.hermeskotlin.ui.settings.LunaSettingsPage
import dev.hermeskotlin.ui.settings.SettingsView
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.VoiceChatState
import org.jetbrains.skia.EncodedImageFormat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Luna's Moonlight drawn to `shared/ui/build/magpie-snapshots/luna-*.png` at 360×880 (2x) in Night and Dawn, to compare
 * with the design's mockup (luna-moonlight.html): the component gallery, the moon orb, the sky, the chat and Settings
 * (the new root page and Appearance), two older dark styles, high contrast with a picked typeface, and the Flip's cover screen.
 */
class LunaDesignSnapshotsTest {

    private fun snapshot(
        name: String,
        scheme: ColorScheme,
        widthDp: Int = 360,
        heightDp: Int = 880,
        palette: AccentPalette = AccentPalette.Gold,
        look: HermesLook = HermesLook.Default,
        stars: Boolean = false,
        content: @Composable () -> Unit,
    ): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        // The chat scrolls its list from an effect, which an offscreen frame can run mid-layout; that throw is the
        // harness's, not the screen's, so it is kept here instead of leaking into the next test class.
        val errors = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale), coroutineContext = Dispatchers.Unconfined + handler) {
            hermesTheme(palette, look)(scheme) {
                // Still: one frame of each animation, the same every run.
                CompositionLocalProvider(LocalLunaMotion provides false, LocalAccentPalette provides palette) {
                    SkyBackground(Modifier.fillMaxSize(), stars = stars) { content() }
                }
            }
        }.use { scene ->
            var image = scene.render(0)
            for (frame in 1..10) {
                Thread.sleep(60)
                image = scene.render(frame * 100_000_000L)
            }
            out.writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
        }
        errors.firstOrNull { "during measure layout" !in it.message.orEmpty() }?.let { throw it }
        assertTrue(out.length() > 1000, "nothing drawn to $out")
        return out
    }

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)

    @Test
    fun theComponentGallery() {
        for ((mode, scheme) in modes) {
            snapshot("luna-gallery-$mode", scheme) { GalleryControls() }
            snapshot("luna-gallery2-$mode", scheme) { GalleryPanels() }
            snapshot("luna-gallery3-$mode", scheme) { GalleryText() }
        }
    }

    @Test
    fun theMoonOrbInEachStateAndFourPhasesWithTheDockAndIcons() {
        for ((mode, scheme) in modes) snapshot("luna-orb-$mode", scheme) { OrbSheet() }
    }

    @Test
    fun theSkyWithAndWithoutStars() {
        for ((mode, scheme) in modes) {
            snapshot("luna-sky-$mode", scheme) { SkyLabel("Sky") }
            snapshot("luna-sky-stars-$mode", scheme, stars = true) { SkyLabel("Sky with stars") }
        }
    }

    @Test
    fun theChatWithAFewReplies() {
        for ((mode, scheme) in modes) snapshot("luna-chat-$mode", scheme) { Box(Modifier.halo()) { Chat() } }
    }

    @Test
    fun settingsAsItIsNow() {
        for ((mode, scheme) in modes) {
            snapshot("luna-settings-$mode", scheme) { Settings() }
            snapshot("luna-settings-appearance-$mode", scheme, heightDp = 1800) { Settings(LunaSettingsPage.Appearance) }
        }
    }

    @Test
    fun twoOlderStylesStillDrawInTheirOwnColours() {
        snapshot("luna-old-graphite", ColorScheme.Dark, palette = AccentPalette.Blue) { GalleryControls() }
        snapshot("luna-old-kanagawa", DarkStyle.Kanagawa.scheme!!, palette = AccentPalette.Blue) { GalleryControls() }
        snapshot("luna-old-light", ColorScheme.Light, palette = AccentPalette.Blue) { Settings() }
    }

    @Test
    fun highContrastAndAPickedTypefaceReplaceTheGlassAndSora() {
        val hc = Appearance3HighContrast.entries.first()
        val look = HermesLook(
            key = "hc-serif",
            font = FontFamily.Serif,
            light = hc.palette(dark = false).mapValues { Color(0xFF000000 or it.value.toLong()) },
            dark = hc.palette(dark = true).mapValues { Color(0xFF000000 or it.value.toLong()) },
        )
        snapshot("luna-high-contrast-night", MoonlightNight, look = look) { GalleryControls() }
        snapshot("luna-high-contrast-dawn", MoonlightDawn, look = look) { GalleryControls() }
    }

    @Test
    fun theFlipsCoverScreen() {
        snapshot("luna-cover-night", MoonlightNight, widthDp = 340, heightDp = 350) { Chat() }
    }

    // ── What's drawn ────────────────────────────────────────────────────────────────────────────────────────────────

    @Composable
    private fun SkyLabel(text: String) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Spacer(48)
            Text("Good evening", style = Theme[typography][display], color = Theme[colors][dev.hermeskotlin.designsystem.text])
            Text(text, style = Theme[typography][body], color = Theme[colors][textSecondary])
        }
    }

    @Composable
    private fun Spacer(dp: Int) = Box(Modifier.height(dp.dp))

    @Composable
    private fun Label(text: String) = SectionLabel(text, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp))

    @Composable
    private fun GalleryControls() {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Spacer(28)
            Text("Components", style = Theme[typography][pageTitle], color = Theme[colors][dev.hermeskotlin.designsystem.text], modifier = Modifier.padding(start = 12.dp))
            Label("Buttons")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button("Allow once", onClick = {}, leadingIcon = Lucide.Check)
                Button("Deny", onClick = {}, variant = ButtonVariant.Secondary)
                Button("Learn more", onClick = {}, variant = ButtonVariant.Ghost)
                Button("Sign out", onClick = {}, variant = ButtonVariant.Danger)
                Button("Outline", onClick = {}, variant = ButtonVariant.Outline, size = ButtonSize.Small)
                Button("Run now", onClick = {}, variant = ButtonVariant.Inverse, size = ButtonSize.Small)
                Button("Off", onClick = {}, enabled = false, size = ButtonSize.Small)
                Button("Saving", onClick = {}, loading = true, size = ButtonSize.Small)
            }
            Label("Chips and tags")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("All", selected = true, onClick = {})
                Chip("Unread", selected = false, onClick = {}, count = 2)
                Chip("Pinned", selected = false, onClick = {})
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SuggestionChip("Add to calendar", onClick = {})
                Tag("Needs you", gold = true, icon = Lucide.Shield)
                Tag("Gateway")
                Badge(2)
            }
            Label("Choice, switch and field")
            SegmentedControl(listOf("Hold", "Tap", "Hands-free"), selected = "Tap", onSelect = {}, optionLabel = { it })
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Switch(true)
                Switch(false)
                IconButton(Lucide.Search, contentDescription = "Search", onClick = {})
                IconButton(Lucide.Ellipsis, contentDescription = "More", onClick = {})
                StatusDot(Status.Ok, "Connected")
                Spinner()
            }
            TextField(rememberTextFieldState("Plan a quiet Sunday"), label = "Text field")
            TextField(rememberTextFieldState(""), placeholder = "Message Hermes", error = "Something went wrong")
        }
    }

    @Composable
    private fun ListRow(icon: ImageVector, tint: Color, title: String, detail: String) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(icon, tint)
            Column {
                Text(title, style = Theme[typography][body], color = Theme[colors][dev.hermeskotlin.designsystem.text])
                Text(detail, style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
    }

    @Composable
    private fun GalleryPanels() {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Spacer(28)
            Label("Toast")
            Toast("Copied to the clipboard", icon = Lucide.Check)
            Toast("Chat archived", icon = Lucide.Inbox, actionLabel = "Undo")
            Label("Sheet, as a phone shows it")
            Box(Modifier.fillMaxWidth().glass(androidx.compose.foundation.shape.RoundedCornerShape(36.dp), Theme[colors][surfaceElevated], floating = true).padding(vertical = 12.dp)) {
                Column {
                    SheetHeader("Trip to Kyoto", "Started today")
                    SheetAction("Copy the chat", Lucide.Copy, onClick = {})
                    SheetAction("Delete the chat", Lucide.Trash2, onClick = {}, destructive = true)
                }
            }
            Label("A glass list")
            Surface(Modifier.fillMaxWidth()) {
                Column {
                    ListRow(Lucide.Server, Theme[colors][tintAmber], "Account & gateways", "Home gateway · connected")
                    ListRow(Lucide.MessageCircle, Theme[colors][tintPeriwinkle], "Chats & replies", "Reading, reply cards, composer")
                    ListRow(Lucide.Bell, Theme[colors][tintRose], "Notifications & inbox", "Alerts, quiet hours, approvals")
                }
            }
            Spacer(8)
            Skeleton(Modifier.fillMaxWidth().height(14.dp))
        }
    }

    @Composable
    private fun GalleryText() {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Spacer(28)
            Label("Markdown")
            Surface(Modifier.fillMaxWidth()) {
                Box(Modifier.padding(14.dp)) {
                    MarkdownText(
                        "### Two easy days\n\nTemples **early**, ramen `late`. See [the map](https://example.com).\n\n" +
                            "> Take the JR Special Rapid from Osaka.\n\n> [!TIP]\n> Buy an ICOCA card first.\n\n" +
                            "| Day | Plan |\n|---|---|\n| 1 | Fushimi Inari |\n| 2 | Arashiyama |\n\n```kotlin\nval day = 2 // easy\n```",
                    )
                }
            }
        }
    }

    @Composable
    private fun OrbSheet() {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Spacer(12)
            Text("Moon orb", style = Theme[typography][pageTitle], color = Theme[colors][dev.hermeskotlin.designsystem.text])
            Row(horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.CenterVertically) {
                MoonOrb(44.dp, MoonOrbState.Idle, phase = MoonPhase.CalmCrescent)
                MoonOrb(44.dp, MoonOrbState.Thinking, phase = MoonPhase.CalmCrescent)
                MoonOrb(44.dp, MoonOrbState.Full)
                MoonOrb(34.dp, MoonOrbState.Idle, phase = MoonPhase.ofAge(10.0))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) { MoonOrb(84.dp, MoonOrbState.Listening(0.8f)) }
                Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) { MoonOrb(84.dp, MoonOrbState.Speaking(0.9f)) }
            }
            // Four phases: a waxing crescent, the first quarter, a waxing gibbous and a waning crescent.
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                for (age in listOf(4.0, 7.4, 11.0, 25.0)) MoonOrb(56.dp, phase = MoonPhase.ofAge(age))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (tint in listOf(tintPeriwinkle, tintLilac, tintMint, tintRose, tintAmber, tintSky, tintSilver)) {
                    TintedIcon(Lucide.Wrench, Theme[colors][tint], size = TintedIconSize.Small)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TintedIcon(Lucide.Clock, Theme[colors][tintRose], size = TintedIconSize.Tile, glow = true)
                TintedIcon(null, Theme[colors][tintPeriwinkle], size = TintedIconSize.Large, letter = "C")
                androidx.compose.foundation.Image(HeraldMark, contentDescription = null, modifier = Modifier.size(56.dp))
                androidx.compose.foundation.Image(lunaCrescent(Theme[colors][background].luminanceBelowHalfForTest()), contentDescription = null, modifier = Modifier.size(40.dp))
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
                FloatingDock(
                    items = listOf(
                        DockItem(Lucide.MessageCircle, "Chats", selected = true, onClick = {}),
                        DockItem(Lucide.Inbox, "Inbox", selected = false, onClick = {}, unread = true),
                        DockItem(Lucide.Sun, "Today", selected = false, onClick = {}),
                        DockItem(Lucide.LayoutGrid, "Menu", selected = false, onClick = {}),
                    ),
                    onTalk = {},
                    talkLabel = "Talk",
                )
            }
        }
    }

    private fun Color.luminanceBelowHalfForTest() = (0.2126f * red + 0.7152f * green + 0.0722f * blue) < 0.5f

    @Composable
    private fun Chat() {
        val reply = "Here's an easy-paced plan, with the temples early before the crowds:\n\n" +
            "**Day 1** · Fushimi Inari at 8, Tōfuku-ji, Gion at dusk\n\n**Day 2** · Bamboo grove, Tenryū-ji, riverside tea\n\n" +
            "> Getting there: the JR Special Rapid from Osaka takes about 30 minutes.\n\n- A small ramen shop near Shijō\n- 10 min from Gion"
        val messages = listOf(
            ChatMessage.User("u1", "Plan two easy days in Kyoto in March. We're coming from Osaka. Temples, and one great ramen place."),
            ChatMessage.Assistant("a1", text = reply, tools = listOf(ToolActivity("t1", "web_search", detail = "Kyoto ramen near Gion"))),
            ChatMessage.User("u2", "Make day 2 cheaper?"),
            ChatMessage.Assistant("a2", text = "Sure: skip the boat and walk the river path instead.", streaming = true),
        )
        ChatView(
            title = "Trip to Kyoto", state = ChatState(storedSessionId = "chat", historyLoaded = true, messages = messages),
            picker = ModelPickerState(), connected = true,
            attachments = emptyList(), attachmentError = null, voiceChat = VoiceChatState(),
            dictation = DictationState(), suggestions = emptyList(), sprite = null,
            placeholder = "Message Hermes", notice = null, actions = PreviewChatActions(),
            readUpTo = null, onReadLatest = null,
            onOpenSidebar = {}, onNewChat = null, onOpenMenu = null, onOpenModels = {},
            onAttach = {}, onDictate = {}, onVoiceChat = {}, onOpenPets = {}, onViewImage = {}, onNotice = {},
        )
    }

    @Composable
    private fun Settings(page: LunaSettingsPage = LunaSettingsPage.Root) {
        SettingsView(AppSettings(), GatewayInfo(), "https://fixture.example", {}, {}, {}, {}, startPage = page)
    }
}
