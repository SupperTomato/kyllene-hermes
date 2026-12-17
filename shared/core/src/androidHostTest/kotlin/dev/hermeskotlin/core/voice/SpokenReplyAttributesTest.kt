package dev.hermeskotlin.core.voice

import android.media.AudioAttributes
import android.media.AudioManager
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class SpokenReplyAttributesTest {
    @Test
    fun repliesPlayAsMediaSpeechSoTheMediaVolumeReachesThem() {
        // Not USAGE_ASSISTANT: from Android 17 that has a volume of its own, which only the phone's assistant app can
        // turn up with the volume keys, and which sat at 0 on a Galaxy's speaker, so every reply played silently.
        val attributes = spokenReplyAttributes()
        assertEquals(AudioAttributes.USAGE_MEDIA, attributes.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, attributes.contentType)
        assertEquals(AudioManager.STREAM_MUSIC, attributes.volumeControlStream)
    }

    @Test
    fun aChainedChatOnCallRoutingKeepsCallAudio() {
        val attributes = spokenReplyAttributes(callAudio = true)
        assertEquals(AudioAttributes.USAGE_VOICE_COMMUNICATION, attributes.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, attributes.contentType)
    }
}
