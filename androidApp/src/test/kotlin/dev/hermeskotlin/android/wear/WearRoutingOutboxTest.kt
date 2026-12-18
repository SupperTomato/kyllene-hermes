package dev.hermeskotlin.android.wear

import dev.hermeskotlin.core.wear.WatchOutbox
import dev.hermeskotlin.wearlink.Wear3PendantNodes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** A voice pendant's node goes to the pendant; every other node, whatever its name, to Wear OS. */
class WearRoutingOutboxTest {

    private class Recording : WatchOutbox {
        val sent = mutableListOf<String>()
        override suspend fun send(node: String, path: String, data: ByteArray): Boolean = sent.add("send $node $path")
        override suspend fun stream(node: String, path: String, data: ByteArray): Boolean = sent.add("stream $node $path")
    }

    @Test
    fun pendantNodesGoToThePendantAndTheRestToWearOs(): Unit = runBlocking {
        val wear = Recording()
        val pendant = Recording()
        val outbox = WearRoutingOutbox(wear, pendant)
        val pendantNode = Wear3PendantNodes.of("00:11:22:33:44:55")

        outbox.send("watch-node", "/luna/status", ByteArray(0))
        outbox.stream("watch-node", "/luna/recording", ByteArray(0))
        outbox.send(pendantNode, "/luna/reply", ByteArray(0))
        // A node named as an older watch link named its own goes to Wear OS too.
        outbox.send("legacy:abc", "/luna/status", ByteArray(0))

        assertEquals(listOf("send watch-node /luna/status", "stream watch-node /luna/recording", "send legacy:abc /luna/status"), wear.sent)
        assertEquals(listOf("send $pendantNode /luna/reply"), pendant.sent)
    }

    @Test
    fun withoutAPendantEverythingGoesToWearOs(): Unit = runBlocking {
        val wear = Recording()
        WearRoutingOutbox(wear).send(Wear3PendantNodes.of("00:11"), "/luna/reply", ByteArray(0))
        assertEquals(1, wear.sent.size)
    }
}
