package dev.hermeskotlin.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The race behind LunaChatSheetsSnapshotsTest's "Detected multithreaded access to SnapshotStateObserver" (merge/luna59),
 * reproduced on purpose: an effect that waits with `delay()` and then scrolls a lazy list, which measures the scene
 * there and then, while the test thread draws it. On `Dispatchers.Unconfined` (the snapshot helpers' old context) the
 * effect wakes on kotlinx's DefaultExecutor (or the dispatcher it came back from) and lays the scene out on that
 * thread, which the test thread then draws as "Detected multithreaded access to SnapshotStateObserver"; on
 * [SceneThread] it runs on the test thread, inside [SceneThread.render].
 */
class SceneThreadTest {

    @Test
    fun aDelayedEffectLaysTheSceneOutOnlyOnTheTestThread() = assertOnTheTestThread { delay(30) }

    /** The chat's own case: a reply parsed on Dispatchers.Default, then a follow-to-end scroll. */
    @Test
    fun anEffectBackFromAnotherDispatcherLaysTheSceneOutOnlyOnTheTestThread() =
        assertOnTheTestThread { withContext(Dispatchers.Default) { Thread.sleep(30) } }

    private fun assertOnTheTestThread(wait: suspend () -> Unit) {
        val sceneThread = SceneThread()
        val (layoutThreads, renderError) = drawAScrollAfter(wait, sceneThread) { scene, nanos -> sceneThread.render(scene, nanos).close() }
        assertNull(renderError, "a frame failed: $renderError")
        assertEquals(setOf(Thread.currentThread().name), layoutThreads, "the scene was laid out off the test thread")
    }

    // TEMP (not committed): the old helpers' context, expected to fail.
    @Test
    fun reproDelayOnTheOldUnconfinedContext() = repro { delay(30) }

    @Test
    fun reproDefaultOnTheOldUnconfinedContext() = repro { withContext(Dispatchers.Default) { Thread.sleep(30) } }

    private fun repro(wait: suspend () -> Unit) {
        val (layoutThreads, renderError) = drawAScrollAfter(wait, Dispatchers.Unconfined) { scene, nanos -> scene.render(nanos).close() }
        renderError?.printStackTrace()
        println("REPRO layoutThreads=$layoutThreads error=$renderError")
        assertNull(renderError, "a frame failed: $renderError")
        assertEquals(setOf(Thread.currentThread().name), layoutThreads, "the scene was laid out off the test thread")
    }

    /** Draws a long list whose effect scrolls it after [wait], and returns the threads that laid it out. */
    private fun drawAScrollAfter(
        wait: suspend () -> Unit,
        context: CoroutineContext,
        render: (ImageComposeScene, Long) -> Unit,
    ): Pair<Set<String>, Throwable?> {
        val testThread = Thread.currentThread()
        val layoutThreads = Collections.synchronizedSet(mutableSetOf<String>())
        val elsewhere = CountDownLatch(1)
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val handler = CoroutineExceptionHandler { _, e -> errors += e }
        var renderError: Throwable? = null
        ImageComposeScene(400, 400, Density(1f), coroutineContext = context + handler) {
            val list = rememberLazyListState()
            LaunchedEffect(Unit) {
                wait()
                list.scrollToItem(40)
            }
            LazyColumn(state = list) {
                items(60) { i ->
                    BasicText(
                        "row $i",
                        Modifier.fillMaxWidth().height(40.dp).layout { measurable, constraints ->
                            layoutThreads += Thread.currentThread().name
                            if (Thread.currentThread() != testThread && elsewhere.count > 0L) {
                                // Hold this measure open, as a slow runner would, while the test thread draws.
                                elsewhere.countDown()
                                Thread.sleep(400)
                            }
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                        },
                    )
                }
            }
        }.use { scene ->
            for (frame in 0L..12L) {
                try {
                    render(scene, frame * 100_000_000L)
                } catch (e: Throwable) {
                    renderError = e
                    break
                }
                elsewhere.await(60, TimeUnit.MILLISECONDS)
            }
        }
        return layoutThreads.toSet() to (renderError ?: errors.firstOrNull())
    }
}
