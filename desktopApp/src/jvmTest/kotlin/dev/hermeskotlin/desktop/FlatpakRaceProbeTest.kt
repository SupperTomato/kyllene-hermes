package dev.hermeskotlin.desktop

import dev.hermeskotlin.ui.update.ManagedUpdatePhase
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Temporary race witness: the old fixture's restart-timeout scenario on the real controller, instrumented. */
class FlatpakRaceProbeTest {
    private class WMon(val emit: (FlatpakUpdateEvent) -> Unit) : FlatpakUpdateMonitor {
        @Volatile var gate: CompletableDeferred<Long>? = null
        override suspend fun update(parent: String) = Unit
        override suspend fun restart(): Long = gate?.await() ?: 42L
        override fun close() = Unit
    }

    private val offThread = AtomicInteger()
    private val appendedAfterWake = AtomicInteger()

    private fun witness() = runBlocking {
        val testThread = Thread.currentThread()
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        val list = Collections.synchronizedList(mutableListOf<WMon>())
        var off = false
        val c = FlatpakUpdateController(scope, open = { emit ->
            WMon(emit).also {
                if (Thread.currentThread() !== testThread) off = true
                list += it
                emit(FlatpakUpdateEvent.Info(FlatpakUpdateInfo("A", "A", "B")))
            }
        }, onRestartAccepted = {}, operationTimeoutMillis = 30)
        c.setEnabled(true)
        c.update()
        list.last().emit(FlatpakUpdateEvent.Progress(2))
        list.last().gate = CompletableDeferred()
        c.restart()
        withTimeout(2_000) { c.state.first { it.phase == ManagedUpdatePhase.Failed } }
        val seen = list.size // where the old test read monitors
        withTimeout(2_000) { while (job.children.any()) delay(1) }
        if (list.size != seen) appendedAfterWake.incrementAndGet()
        if (off) offThread.incrementAndGet()
        c.close(); scope.cancel()
    }

    @Test
    fun probe() {
        val n = 4000
        val pool = Executors.newFixedThreadPool(4)
        val errors = AtomicInteger()
        repeat(n) { pool.execute { try { witness() } catch (t: Throwable) { errors.incrementAndGet(); t.printStackTrace() } } }
        pool.shutdown(); pool.awaitTermination(30, TimeUnit.MINUTES)
        println("WITNESS runs=$n reopenOnAnotherThread=${offThread.get()} appendedAfterTheTestThreadWoke=${appendedAfterWake.get()} errors=${errors.get()}")
    }
}
