package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.InMemoryBlobFile
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A gateway dictation's recording kept on the device until its words are in the draft. */
class DictationClipsTest {

    private class Disk {
        val files = mutableMapOf<String, InMemoryBlobFile>()
        val kv = InMemoryKeyValueStore()
        fun store() = DictationClipStore({ id -> files.getOrPut(id) { InMemoryBlobFile() } }, kv)
    }

    /** A WAV of [seconds] of 16 kHz mono silence, as the recorders make. */
    private fun wavOf(seconds: Int) = wav(ByteArray(seconds * 16_000 * 2), 16_000)

    private val gateway = "https://hermes.example.ts.net"

    @Test
    fun aKeptRecordingIsOfferedOnlyOnceItsDictationLetsGo() = runTest {
        val clips = DictationClips(Disk().store(), now = { 1_000 })
        val clip = assertNotNull(clips.keep(wavOf(12), "audio/wav", gateway, "work"))
        assertEquals(12_000, clip.millis)
        // Still the dictation's own: not offered.
        assertEquals(emptyList(), clips.offered(gateway, "work").first())
        clips.release(clip)
        assertEquals(listOf(clip.id), clips.offered(gateway, "work").first().map { it.id })
        // Only for its gateway and profile.
        assertEquals(emptyList(), clips.offered(gateway, null).first())
        assertEquals(emptyList(), clips.offered("https://other.example.ts.net", "work").first())
    }

    @Test
    fun aBriefGapIsTriedAgainQuietlyAndARefusalIsnt() = runTest {
        val clips = DictationClips(Disk().store(), retryDelaysMs = listOf(3_000, 8_000))
        val clip = clips.keep(wavOf(2), "audio/wav", gateway, null)
        var tries = 0
        val result = clips.transcribe(clip) {
            tries++
            if (tries < 3) ApiResult.Unavailable("connection reset") else ApiResult.Success("deploy the site")
        }
        assertEquals(ApiResult.Success("deploy the site"), result)
        assertEquals(3, tries)
        assertEquals(11_000, currentTime)

        var refused = 0
        val failed = clips.transcribe(clip) {
            refused++
            ApiResult.Failed(400, "Audio payload is not valid")
        }
        assertIs<ApiResult.Failed>(failed)
        assertEquals(1, refused)
        val noted = clips.clips.value.single()
        assertEquals(3, noted.attempts)
        assertEquals("Audio payload is not valid", noted.lastError)
    }

    @Test
    fun withoutAKeptClipItsOneTryAsBefore() = runTest {
        val clips = DictationClips(Disk().store())
        var tries = 0
        clips.transcribe(null) { tries++; ApiResult.Unavailable("down") }
        assertEquals(1, tries)
    }

    @Test
    fun wordsInTheDraftLetTheRecordingGoAndALongSilentOneStays() = runTest {
        val disk = Disk()
        val clips = DictationClips(disk.store())
        val spoken = clips.keep(wavOf(3), "audio/wav", gateway, null)!!
        clips.settle(spoken, "deploy the site")
        assertTrue(clips.clips.value.isEmpty())
        assertNull(disk.kv.get(DictationClipStore.KEY))

        val short = clips.keep(wavOf(3), "audio/wav", gateway, null)!!
        clips.settle(short, "")
        assertTrue(clips.clips.value.isEmpty())

        // Ten seconds or more with no words back: the gateway answers empty only for quiet audio, so it's kept.
        val long = clips.keep(wavOf(15), "audio/wav", gateway, null)!!
        clips.settle(long, " ")
        assertEquals(listOf(long.id), clips.offered(gateway, null).first().map { it.id })
    }

    @Test
    fun whatAnEarlierRunLeftIsOfferedAndTheOldOnesGo() = runTest {
        val disk = Disk()
        var now = 0L
        val first = DictationClips(disk.store(), now = { now })
        val old = first.keep(wavOf(1), "audio/wav", gateway, null)!!
        now = DictationClips.MAX_AGE_MS - 1_000
        val recent = first.keep(wavOf(1), "audio/wav", gateway, null)!!
        // The app stopped while both were going up.

        now += 2_000
        val next = DictationClips(disk.store(), now = { now })
        next.load()
        assertEquals(listOf(recent.id), next.offered(gateway, null).first().map { it.id })
        assertTrue(old.id !in disk.kv.get(DictationClipStore.KEY).orEmpty())
    }

    @Test
    fun retryWritesItDownAndLeavesTheDeletingToTheDraft() = runTest {
        val clips = DictationClips(Disk().store())
        val clip = clips.keep(wavOf(4), "audio/wav", gateway, null)!!
        clips.release(clip)
        var sent: ByteArray? = null
        val result = clips.retry(clip) { audio, mime ->
            sent = audio
            assertEquals("audio/wav", mime)
            ApiResult.Success("deploy the site")
        }
        assertEquals(ApiResult.Success("deploy the site"), result)
        assertEquals(wavOf(4).size, sent?.size)
        // Still kept until the words are in the draft.
        assertEquals(1, clips.clips.value.size)
        clips.delete(clip.id)
        assertTrue(clips.clips.value.isEmpty())
    }

    @Test
    fun aRetryWhoseAudioIsGoneTakesTheRowAway() = runTest {
        val disk = Disk()
        val clips = DictationClips(disk.store())
        val clip = clips.keep(wavOf(4), "audio/wav", gateway, null)!!
        clips.release(clip)
        disk.files.getValue(clip.id).delete()
        assertNull(clips.retry(clip) { _, _ -> error("nothing to send") })
        assertTrue(clips.clips.value.isEmpty())
    }

    @Test
    fun aRecordingStillOwnedIsNotRetried() = runTest {
        val clips = DictationClips(Disk().store())
        val clip = clips.keep(wavOf(4), "audio/wav", gateway, null)!!
        assertNull(clips.retry(clip) { _, _ -> error("its dictation still owns it") })
    }

    @Test
    fun theLengthComesFromTheWavHeader() {
        assertEquals(2_000, wavMillis(wavOf(2)))
        assertEquals(0, wavMillis(byteArrayOf(1, 2, 3)))
    }
}
