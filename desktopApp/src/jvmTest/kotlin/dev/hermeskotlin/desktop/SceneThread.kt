package dev.hermeskotlin.desktop

import androidx.compose.ui.ImageComposeScene
import kotlinx.coroutines.CoroutineDispatcher
import org.jetbrains.skia.Image
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext

/**
 * The coroutine dispatcher of a test's [ImageComposeScene], standing in for the app's UI thread: it only queues work,
 * and [render] runs that work on the test thread before it draws a frame.
 *
 * With `Dispatchers.Unconfined` a coroutine woken by `delay()` (kotlinx's DefaultExecutor) or by another dispatcher
 * kept running on the thread that woke it, so the scene's effects, and a measure one forced (a lazy list's
 * `scrollToItem`), could lay the scene out there while the test thread drew it: "Detected multithreaded access to
 * SnapshotStateObserver" (LunaChatSheetsSnapshotsTest on merge/luna59). A copy of shared/ui's jvmTest SceneThread,
 * which SceneThreadTest checks.
 */
internal class SceneThread : CoroutineDispatcher() {
    private val queue = ConcurrentLinkedQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        queue.add(block)
    }

    /** Runs the queued work, and the work it queues in turn, on the calling thread. */
    fun drain() {
        // A coroutine that keeps yielding would never let the queue empty: leave it for the next frame.
        repeat(100_000) { (queue.poll() ?: return).run() }
    }

    /** Runs the scene's queued coroutines on this (the test) thread, then draws [scene] at [nanoTime]. */
    fun render(scene: ImageComposeScene, nanoTime: Long = 0): Image {
        drain()
        return scene.render(nanoTime)
    }
}
