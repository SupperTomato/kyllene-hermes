package dev.hermeskotlin.android.wear

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.scale
import dev.hermeskotlin.android.pebble.PebbleOutbox
import dev.hermeskotlin.android.pebble.PebbleRequests
import dev.hermeskotlin.android.pebble.PebbleRinger
import dev.hermeskotlin.android.pebble.RoutingOutbox
import dev.hermeskotlin.core.wear.WatchOutbox
import dev.hermeskotlin.core.wear.WatchRelay
import dev.hermeskotlin.ui.calls.PhoneCallModel
import dev.hermeskotlin.ui.chat.decodeImageBitmap
import dev.hermeskotlin.ui.voice.CatalogueWatchCallWords
import dev.hermeskotlin.ui.voice.WatchCalls
import dev.hermeskotlin.wearlink.CallPicture
import java.io.ByteArrayOutputStream
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** Qualifier for the flavor-provided Wear OS [WatchOutbox] (`PhoneOutbox` in `full`, no-op in `foss`). */
val wearOsOutbox = named("wearOsOutbox")

/**
 * The watch companion's phone side: the relay to Hermes, its live calls, the Data Layer (in `full`) and the Pebble
 * link under them, and its request notifications.
 */
val wearModule = module {
    single { PebbleOutbox(androidContext(), get(), get(), get(), audio = { getOrNull() }) }
    // Pebble audio (wear3): memos into the notes inbox, recorded questions, the reply's voice on the speaker.
    single {
        dev.hermeskotlin.android.wear3.Wear3PebbleAudioBridge(
            androidContext(), get(), get(), relay = { get() }, inbox = { getOrNull() }, engines = { getOrNull() }, gateways = { getOrNull() },
        )
    }
    single<WatchOutbox> { RoutingOutbox(get(wearOsOutbox), get(), get<dev.hermeskotlin.android.wear3.Wear3Pendants>()) }
    // The Bluetooth voice pendant (wear3): off until turned on; Settings reaches it as a Wear3PendantControl.
    single { dev.hermeskotlin.android.wear3.Wear3Pendants(androidContext(), get(), get(), relay = { get() }, engines = { getOrNull() }) }
    single<dev.hermeskotlin.ui.settings.Wear3PendantControl> { get<dev.hermeskotlin.android.wear3.Wear3Pendants>() }
    // Voice mode's camera (wear3): the back camera, one frame at a time, only when Settings and the words want one.
    single<dev.hermeskotlin.ui.voice.Wear3FrameSource> { dev.hermeskotlin.android.wear3.Wear3PhoneCamera(androidContext()) }
    single { PebbleRequests(get(), get(), get(), get(), get()) }
    single { PebbleRinger(androidContext(), get(), get(), get(), get()) }
    // A watch request's reply may be read on the phone with Read replies where your earphones are on (talkwatch4).
    single { WatchRelay(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), CatalogueWatchCallWords, phoneOutput = dev.hermeskotlin.ui.voice.PhoneReplyVoice(get())) }
    // The watch's live calls are kept with the phone's (LiveTranscripts), and take its Watch live call silence.
    single { WatchCalls(get(), get(), get(), get(), get(), ::callThumbnail, transcripts = getOrNull(), settings = get()) }
    single { WearRequests(get(), get()) }
    // A call for an answer picked up on the phone holds its chat as a call from the watch does.
    // Spelled out, for the live transcripts it keeps.
    viewModel { PhoneCallModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), liveTranscripts = getOrNull()) }
}

internal fun callThumbnail(bytes: ByteArray): ByteArray? {
    val bitmap = decodeImageBitmap(bytes, CallPicture.MAX_EDGE)?.asAndroidBitmap() ?: return null
    encodeCallThumbnail(bitmap)?.let { return it }
    // A noisy 160px PNG can exceed the message cap. A 96px RGBA PNG fits even without compression.
    val longest = maxOf(bitmap.width, bitmap.height)
    val width = (bitmap.width * 96 / longest).coerceAtLeast(1)
    val height = (bitmap.height * 96 / longest).coerceAtLeast(1)
    return encodeCallThumbnail(bitmap.scale(width, height))
}

private fun encodeCallThumbnail(bitmap: Bitmap): ByteArray? {
    return ByteArrayOutputStream().use { output ->
        val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        if (bitmap.compress(format, 82, output) && output.size() <= CallPicture.MAX_IMAGE_BYTES) output.toByteArray() else null
    }
}
