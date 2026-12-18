package dev.hermeskotlin.wear

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.timeTextCurvedText
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.tiles.renderer.TileRenderer
import dev.hermeskotlin.wearlink.ChatList
import dev.hermeskotlin.wearlink.WatchBot
import dev.hermeskotlin.wearlink.WatchChat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertTrue

/**
 * Luna on the watch, drawn on the JVM with real pixels on a round 454 px screen (227dp at 2x, the size of a
 * Galaxy Watch's): the home at rest and at work, listening, a chat, the chats, a call, a ring and the tile. Each is
 * written to `wearApp/build/magpie-snapshots/luna-wear-*.png` with the bezel masked. Reply screens also capture
 * the scroll end and check that the final action is displayed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LunaWearSnapshotsTest {

    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(RegisterHostActivity()).around(composeRule)

    private val now = 1_765_000_000_000L
    private val chats = ChatList(
        chats = listOf(
            WatchChat("c1", "Weekend in Kyoto", activityAt = (now - 4 * 60_000) / 1000.0),
            WatchChat("c2", "Garden watering plan", activityAt = (now - 3 * 3_600_000) / 1000.0),
            WatchChat("c3", "Book club notes", activityAt = (now - 2 * 86_400_000L) / 1000.0),
        ),
        bots = listOf(WatchBot("research", "Researcher", activityAt = (now - 600_000) / 1000.0)),
    )

    @Test
    fun homeAtRest() = snap("home") {
        LunaTalkView(
            mood = OrbMood.Idle, level = 0f, moving = false, contextPercent = null,
            orbLabel = "Talk to Hermes", chatTitle = "Hermes",
            pill = LunaPill(R.string.wear_tap_to_talk, R.drawable.ic_mic, gold = true) {},
            caption = null, glance = "Rain after 4 pm", notice = null, said = null, reply = null,
            big = true, canOpenHistory = false, onOrb = {}, onChats = {}, onHistory = {}, onDismissNotice = {},
        )
    }

    @Test
    fun homeAtWork() = snap("home-working") {
        LunaTalkView(
            mood = OrbMood.Working, level = 0f, moving = false, contextPercent = 42,
            orbLabel = "Stop", chatTitle = "Weekend in Kyoto",
            pill = LunaPill(R.string.wear_stop, null, gold = false) {},
            caption = "Searching the web", glance = null, notice = null,
            said = "What should we pack for Kyoto?", reply = null,
            big = false, canOpenHistory = true, onOrb = {}, onChats = {}, onHistory = {}, onDismissNotice = {},
        )
    }

    @Test
    fun homeWithAReply() {
        val scrollToEnd = mutableStateOf(false)
        snap("home-reply") {
            val state = rememberTransformingLazyColumnState()
            LaunchedEffect(scrollToEnd.value) {
                if (scrollToEnd.value) state.scrollToItem(5)
            }
            LunaTalkView(
                mood = OrbMood.Idle, level = 0f, moving = false, contextPercent = 64,
                orbLabel = "Talk to Hermes", chatTitle = "Weekend in Kyoto",
                pill = LunaPill(R.string.wear_tap_to_talk, R.drawable.ic_mic, gold = true) {},
                caption = null, glance = null, notice = null,
                said = "Will it rain on Saturday?",
                reply = "Light rain after 4 pm, so plan the temples for the morning and keep the tea house for later.",
                big = false, canOpenHistory = true, listState = state,
                onOrb = {}, onChats = {}, onHistory = {}, onDismissNotice = {},
            )
        }
        composeRule.runOnIdle { scrollToEnd.value = true }
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.wear_history_view)).assertIsDisplayed()
        capture("home-reply-end", checkGold = false)
    }

    @Test
    fun voiceListening() = snap("voice") {
        LunaTalkView(
            mood = OrbMood.Listening, level = 0.2f, moving = false, contextPercent = null,
            orbLabel = "Done talking", chatTitle = "Hermes",
            pill = LunaPill(R.string.wear_done_talking, R.drawable.ic_mic, gold = true) {},
            caption = "Listening\u2026", glance = null, notice = null, said = null, reply = null,
            big = true, canOpenHistory = false, onOrb = {}, onChats = {}, onHistory = {}, onDismissNotice = {},
        )
    }

    @Test
    fun aChat() {
        val scrollToEnd = mutableStateOf(false)
        snap("chat", checkGold = false) {
            val state = rememberTransformingLazyColumnState()
            LaunchedEffect(scrollToEnd.value) {
                if (scrollToEnd.value) state.scrollToItem(3)
            }
            LunaHistoryView(
                title = "Weekend in Kyoto",
                replier = "Hermes",
                pieces = listOf(
                    HistoryPiece("1:0", "user", "Will it rain on Saturday?", null),
                    HistoryPiece("2:0", "assistant", "Light rain after 4 pm. Plan the temples for the morning.", "Light rain after 4 pm."),
                ),
                loading = false, error = null, empty = "", canLoadOlder = false, state = state,
                onOlder = {}, onRefresh = {}, onRead = { _, _ -> },
            )
        }
        composeRule.runOnIdle { scrollToEnd.value = true }
        composeRule.onNodeWithContentDescription(composeRule.activity.getString(R.string.wear_history_read)).assertIsDisplayed()
        capture("chat-end")
    }

    @Test
    fun theChats() = snap("chats") {
        LunaChatsView(
            list = chats, showBots = false, onShowBots = {}, pickedChat = "c1", pickedBot = null,
            onNewChat = {}, onSettings = {}, onRetry = {}, onPickChat = {}, onPickBot = {}, nowMillis = now,
        )
    }

    @Test
    fun aCall() = snap("call") {
        // On the sky and halo the talk screen puts behind a call, with the clock above it.
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().halo(OrbMood.Speaking, MaterialTheme.colorScheme.primaryContainer)) {
            CallScreen(
                WatchCallState("c1", CallStage.Live, speaking = true),
                OrbMood.Speaking, moving = false, title = "Weekend in Kyoto", onMute = {}, onEnd = {},
            )
        }
    }

    @Test
    fun aRing() = snap("ring", time = false, scaffold = false) {
        RingScreen(title = "Weekend in Kyoto", approval = true, onDecline = {}, onAnswer = {})
    }

    @Test
    fun theTile() {
        val context = composeRule.activity
        val model = LunaTileModel(LunaTileCounts(chatsToday = 2, approvals = 1), lastReply = null, fill = TILE_GOLD, onFill = TILE_ON_GOLD)
        val element = lunaTileLayout(context, model, lunaTileLaunch(context, "ask", true), lunaTileLaunch(context, "open", false), AskTileService.WAVE, AskTileService.MOON)
        val layout = LayoutElementBuilders.Layout.Builder().setRoot(element).build()
        val parent = FrameLayout(context)
        val size = (227 * context.resources.displayMetrics.density).toInt()
        val renderer = TileRenderer(context, { it.run() }, {})
        val future = renderer.inflateAsync(layout, AskTileService.lunaTileResources(), parent)
        ShadowLooper.idleMainLooper()
        future.get(10, TimeUnit.SECONDS)
        parent.setBackgroundColor(android.graphics.Color.BLACK)
        parent.measure(View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, size, size)
        ShadowLooper.idleMainLooper()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bitmap))
        // The renderer clips rounded corners through the view's outline, which a software canvas doesn't apply: the
        // chips' corners show square here, round on a watch.
        save("tile", bitmap)
    }

    /** Draws [content] full screen in the watch's theme, with the clock along the top as the app has it. */
    private fun snap(
        name: String,
        time: Boolean = true,
        scaffold: Boolean = true,
        checkGold: Boolean = true,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            MaterialTheme(colorScheme = watchColors(null)) {
                if (scaffold) {
                    AppScaffold(timeText = { if (time) TimeText { timeTextCurvedText("10:09") } }) { content() }
                } else {
                    content()
                }
            }
        }
        capture(name, checkGold)
    }

    private fun capture(name: String, checkGold: Boolean = true) {
        composeRule.waitForIdle()
        val view = composeRule.activity.window.decorView.findComposeView() ?: error("no compose view")
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        save(name, bitmap, checkGold)
    }

    private fun save(name: String, bitmap: Bitmap, checkGold: Boolean = true) {
        // The round screen: what's outside it isn't seen on the watch.
        val round = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(round).apply {
            drawBitmap(bitmap, 0f, 0f, null)
            val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
            val mask = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Canvas(mask).drawCircle(bitmap.width / 2f, bitmap.height / 2f, bitmap.width / 2f, Paint(Paint.ANTI_ALIAS_FLAG))
            drawBitmap(mask, 0f, 0f, clear)
        }
        val dir = File("build/magpie-snapshots").apply { mkdirs() }
        File(dir, "luna-wear-$name.png").outputStream().use { round.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (checkGold) assertTrue(goldPixels(round) > 40, "$name: the moon's or the pill's gold should show")
    }

    /** How many pixels are about the moon's gold: a blank or failed drawing has none. */
    private fun goldPixels(bitmap: Bitmap): Int {
        var n = 0
        for (y in 0 until bitmap.height step 2) for (x in 0 until bitmap.width step 2) {
            val c = bitmap.getPixel(x, y)
            val r = android.graphics.Color.red(c)
            val g = android.graphics.Color.green(c)
            val b = android.graphics.Color.blue(c)
            if (r > 190 && g > 140 && b < 170 && r - b > 50) n++
        }
        return n
    }

    private class RegisterHostActivity : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
                base.evaluate()
            }
        }
    }
}

/** The Compose root inside a view tree, without depending on Compose's internal class. */
private fun View.findComposeView(): View? {
    if (javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return this
    val group = this as? ViewGroup ?: return null
    for (index in 0 until group.childCount) group.getChildAt(index).findComposeView()?.let { return it }
    return null
}
