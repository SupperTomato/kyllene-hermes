package dev.hermeskotlin.android.pebble

import dev.hermeskotlin.core.wear.WatchOutbox

/**
 * One [WatchOutbox] for every watch: a Pebble's node goes to [pebble], a voice pendant's to [pendant] (wear3), any other
 * to Wear OS's Data Layer ([wear]).
 */
class RoutingOutbox(private val wear: WatchOutbox, private val pebble: PebbleOutbox, private val pendant: WatchOutbox? = null) : WatchOutbox {

    override suspend fun send(node: String, path: String, data: ByteArray): Boolean =
        outboxFor(node).send(node, path, data)

    override suspend fun stream(node: String, path: String, data: ByteArray): Boolean =
        outboxFor(node).stream(node, path, data)

    private fun outboxFor(node: String): WatchOutbox = when {
        PebbleOutbox.isPebble(node) -> pebble
        pendant != null && dev.hermeskotlin.wearlink.Wear3PendantNodes.isPendant(node) -> pendant
        else -> wear
    }
}
