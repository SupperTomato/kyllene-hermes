package dev.hermeskotlin.wear

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture

/**
 * Luna's tile ([lunaTileLayout]): a gold moon that calls the phone's default target, and what's waiting, or the first
 * lines of the last reply. Updated when a reply comes in ([WatchLink] asks for it), when the phone's chat list or the
 * rings change ([followForLunaTile]), and when the phone's accent changes.
 */
class AskTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val app = HeraldWatch.of(this)
        val store = app.store
        val last = store.lastReply?.let(::spokenText)?.takeIf { it.isNotBlank() }
        val accent = store.accent.value
        val (approvals, questions) = ringCounts(app.rings.ringing.value.values)
        val model = LunaTileModel(
            counts = LunaTileCounts(LunaTileNotes(this).chatsToday(), approvals, questions),
            lastReply = last,
            fill = accent?.fill ?: TILE_GOLD,
            onFill = accent?.onFill ?: TILE_ON_GOLD,
        )
        val layout = lunaTileLayout(this, model, call = lunaTileLaunch(this, "ask", call = true), open = lunaTileLaunch(this, "open", call = false), wave = WAVE, sphere = MOON)
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
            .build()
        return done(tile)
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        done(lunaTileResources())

    private fun <T : Any> done(value: T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { it.set(value) }

    internal companion object {
        const val RESOURCES_VERSION = "4"
        const val WAVE = "wave"
        const val MOON = "moon"

        /** The tile's images: the voice wave, and the gold moon it sits on. */
        fun lunaTileResources(): ResourceBuilders.Resources = ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .addIdToImageMapping(
                WAVE,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(R.drawable.ic_wave).build())
                    .build(),
            )
            .addIdToImageMapping(
                MOON,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(R.drawable.tile_moon).build())
                    .build(),
            )
            .build()
    }
}

/** The soft ring round the tile's moon: [fill] at a quarter strength, as the accent's glow. */
internal fun softRing(fill: Int): Int = (fill and 0x00FFFFFF) or 0x40000000
