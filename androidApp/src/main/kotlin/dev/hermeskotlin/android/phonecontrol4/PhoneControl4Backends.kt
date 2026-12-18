package dev.hermeskotlin.android.phonecontrol4

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import dev.hermeskotlin.android.phone.PhoneToolUploads
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phonecontrol4.ControlBackend
import dev.hermeskotlin.core.phonecontrol4.ControlDirection
import dev.hermeskotlin.core.phonecontrol4.ControlKey
import dev.hermeskotlin.core.phonecontrol4.ControlScreenState
import dev.hermeskotlin.core.phonecontrol4.ControlWay
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Shell
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4UiXml
import dev.hermeskotlin.core.phonecontrol4.ShizukuState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Shizuku as Luna sees it; the `full` build has it (PhoneControl4ShizukuLink.kt), `foss` doesn't ([phoneControl4Shizuku]
 * returns null there). Its service runs with the shell's rights and takes only [PhoneControl4Shell]'s commands.
 */
interface PhoneControl4Shizuku {
    fun state(): ShizukuState

    fun requestPermission()

    /** Runs an allowed command; null when it worked, else why not. */
    suspend fun exec(argv: List<String>): String?

    /** `uiautomator dump`'s XML of the screen. */
    suspend fun dumpUi(): String

    /** The app in front and whether its window is secure (`dumpsys window`), each null when unknown. */
    suspend fun focusedWindow(): Pair<String?, Boolean?>

    /** A JPEG of the screen, at most 1080 pixels on its long side. */
    suspend fun screencap(): ByteArray

    /** Lets go of Shizuku's service (control switched off). */
    fun release()
}

/** Through Luna's accessibility service. */
internal class AccessibilityControl(private val context: Context, private val uploads: PhoneToolUploads?) : ControlBackend {
    override val way = ControlWay.Accessibility
    override val replaces = true

    private fun service(): PhoneControl4Service = PhoneControl4Service.active
        ?: throw PhoneToolException("Luna's control service isn't running: the user turns it on in Settings › Phone › Screen control.")

    override suspend fun screen(): ControlScreenState = service().screen()

    override suspend fun appAt(screen: ControlScreenState, x: Float, y: Float): String? = service().appAt(x, y) ?: screen.app

    override suspend fun tap(x: Float, y: Float, long: Boolean) = service().tap(x, y, long)

    override suspend fun swipe(x: Float, y: Float, x2: Float, y2: Float, ms: Int) = service().swipe(x, y, x2, y2, ms)

    override suspend fun scroll(direction: ControlDirection, x: Float?, y: Float?, screen: ControlScreenState) = service().scroll(direction, x, y)

    override suspend fun type(text: String) = service().type(text)

    override suspend fun key(key: ControlKey) = service().key(key)

    override suspend fun wake() = phoneControl4Wake(context)

    override suspend fun screenshot(): Pair<String, Float> {
        val bitmap = service().capture()
        return phoneControl4Upload(context, uploads, bitmap)
    }
}

/** Through Shizuku: the same steps as `input` commands, the screen from `uiautomator dump`. */
internal class ShizukuControl(private val context: Context, private val link: PhoneControl4Shizuku, private val uploads: PhoneToolUploads?) : ControlBackend {
    override val way = ControlWay.Shizuku

    // `input text` types at the cursor.
    override val replaces = false

    override suspend fun screen(): ControlScreenState {
        val xml = link.dumpUi()
        val nodes = PhoneControl4UiXml.parse(xml)
        val (app, secure) = link.focusedWindow()
        return ControlScreenState(app ?: nodes.firstOrNull { it.app != null }?.app, nodes, secure, PhoneControl4UiXml.passwordFocused(xml))
    }

    private suspend fun run(argv: List<String>): Boolean {
        val error = link.exec(argv) ?: return true
        throw PhoneToolException("Shizuku couldn't do it: ${error.take(200)}")
    }

    override suspend fun tap(x: Float, y: Float, long: Boolean) = run(if (long) PhoneControl4Shell.longPress(x, y) else PhoneControl4Shell.tap(x, y))

    override suspend fun swipe(x: Float, y: Float, x2: Float, y2: Float, ms: Int) = run(PhoneControl4Shell.swipe(x, y, x2, y2, ms))

    override suspend fun scroll(direction: ControlDirection, x: Float?, y: Float?, screen: ControlScreenState): Boolean {
        val lists = screen.nodes.filter { it.scrollable && !it.bounds.empty }
        val list = if (x != null && y != null) lists.filter { it.bounds.contains(x, y) }.minByOrNull { it.bounds.area } else lists.maxByOrNull { it.bounds.area }
        val whole = screen.nodes.maxByOrNull { it.bounds.area }?.bounds
        return run(PhoneControl4Shell.scroll(direction, list?.bounds, whole?.right ?: 1080, whole?.bottom ?: 2400))
    }

    override suspend fun type(text: String) = run(PhoneControl4Shell.text(text))

    override suspend fun key(key: ControlKey) = run(PhoneControl4Shell.key(key))

    override suspend fun wake() {
        run(PhoneControl4Shell.wake())
    }

    override suspend fun screenshot(): Pair<String, Float> {
        val jpeg = link.screencap()
        if (jpeg.isEmpty()) throw PhoneToolException("Shizuku didn't take the screenshot; try again in a moment.")
        val bitmap = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) }
            ?: throw PhoneToolException("Shizuku's screenshot couldn't be read.")
        return phoneControl4Upload(context, uploads, bitmap)
    }
}

/** Turns the screen on if it dimmed, never past the lock screen. */
internal fun phoneControl4Wake(context: Context) {
    val intent = Intent(context, PhoneControl4WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    runCatching { context.startActivity(intent) }
}

/**
 * [bitmap] as a JPEG at most [MAX_EDGE] pixels on its long side, put on the gateway the way a tool's photo goes
 * (PhoneToolUploads); the phone's copy is deleted once it's sent. Returns the path there and the scale to the screen.
 */
internal suspend fun phoneControl4Upload(context: Context, uploads: PhoneToolUploads?, bitmap: Bitmap): Pair<String, Float> {
    val to = uploads ?: throw PhoneToolException("The phone can't send files to the gateway right now.")
    val screenEdge = max(context.resources.displayMetrics.widthPixels, context.resources.displayMetrics.heightPixels).coerceAtLeast(1)
    val file = withContext(Dispatchers.Default) {
        val edge = max(bitmap.width, bitmap.height)
        val scaled = if (edge > MAX_EDGE) {
            val f = MAX_EDGE.toFloat() / edge
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
        } else bitmap
        val dir = File(context.cacheDir, "phonecontrol4").apply { mkdirs() }
        val out = File(dir, "screen-${System.currentTimeMillis()}.jpg")
        out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        Triple(out, scaled.width, scaled.height)
    }
    val (out, w, h) = file
    return try {
        val path = to.upload(Uri.fromFile(out), out.name, "image/jpeg")
        path to (max(w, h).toFloat() / screenEdge).coerceIn(0.05f, 1f)
    } finally {
        withContext(Dispatchers.IO) { out.delete() }
    }
}

private const val MAX_EDGE = 1080
