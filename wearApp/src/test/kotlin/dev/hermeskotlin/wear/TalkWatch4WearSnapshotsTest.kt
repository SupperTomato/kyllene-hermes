package dev.hermeskotlin.wear

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.timeTextCurvedText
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
import java.io.File
import kotlin.test.assertTrue

/**
 * The watch's Settings row for the wake phrase out of view (talkwatch4), drawn as LunaWearSnapshotsTest draws Luna's
 * watch screens: on, and (disabled) on a watch without on-device recognition. Written to
 * `wearApp/build/magpie-snapshots/luna-wear-talkwatch4-wake.png`, the bezel masked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TalkWatch4WearSnapshotsTest {
    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(RegisterHost()).around(composeRule)

    @Test
    fun theWakeRows() {
        composeRule.setContent {
            MaterialTheme(colorScheme = watchColors(null)) {
                AppScaffold(timeText = { TimeText { timeTextCurvedText("10:09") } }) {
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 40.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    ) {
                        WatchWakeBackgroundSwitch(on = true, available = true) {}
                        WatchWakeBackgroundSwitch(on = false, available = false) {}
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No on-device speech").assertIsDisplayed()
        val view = composeRule.activity.window.decorView.composeView() ?: error("no compose view")
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val round = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(round).apply {
            drawBitmap(bitmap, 0f, 0f, null)
            val mask = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Canvas(mask).drawCircle(bitmap.width / 2f, bitmap.height / 2f, bitmap.width / 2f, Paint(Paint.ANTI_ALIAS_FLAG))
            drawBitmap(mask, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        }
        val file = File(File("build/magpie-snapshots").apply { mkdirs() }, "luna-wear-talkwatch4-wake.png")
        file.outputStream().use { round.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    private class RegisterHost : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
                base.evaluate()
            }
        }
    }
}

private fun View.composeView(): View? {
    if (javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return this
    val group = this as? ViewGroup ?: return null
    for (index in 0 until group.childCount) group.getChildAt(index).composeView()?.let { return it }
    return null
}
