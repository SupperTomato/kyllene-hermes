package dev.hermeskotlin.android.wear

import dev.hermeskotlin.core.wear.WatchOutbox
import dev.hermeskotlin.wearlink.Wear3PendantNodes

/** One [WatchOutbox] for every watch: a voice pendant's node goes to [pendant] (wear3), any other to Wear OS's Data Layer ([wear]). */
class WearRoutingOutbox(private val wear: WatchOutbox, private val pendant: WatchOutbox? = null) : WatchOutbox {

    override suspend fun send(node: String, path: String, data: ByteArray): Boolean =
        outboxFor(node).send(node, path, data)

    override suspend fun stream(node: String, path: String, data: ByteArray): Boolean =
        outboxFor(node).stream(node, path, data)

    private fun outboxFor(node: String): WatchOutbox =
        if (pendant != null && Wear3PendantNodes.isPendant(node)) pendant else wear
}
