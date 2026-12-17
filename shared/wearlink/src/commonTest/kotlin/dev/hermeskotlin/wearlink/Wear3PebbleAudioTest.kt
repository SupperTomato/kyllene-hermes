package dev.hermeskotlin.wearlink

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Wear3PebbleAudioTest {

    @Test
    fun crcIsZlibs() {
        assertEquals(0xCBF43926.toInt(), wear3Crc32("123456789".encodeToByteArray()))
        // Taken in pieces, the same.
        val a = wear3Crc32("12345".encodeToByteArray())
        assertEquals(0xCBF43926.toInt(), wear3Crc32("6789".encodeToByteArray(), a))
    }

    @Test
    fun aMemoComesInOrderAndChecked() {
        val audio = ByteArray(1_000) { (it * 7).toByte() }
        val memo = Wear3PebbleMemo(1, audio.size, wear3Crc32(audio), 0, ask = false, chatId = null)
        assertTrue(memo.add(0, audio.copyOfRange(0, 400)))
        // A piece out of place is turned away; the watch goes on from what the phone has.
        assertFalse(memo.add(800, audio.copyOfRange(800, 1_000)))
        assertEquals(400, memo.received)
        assertNull(memo.whole())
        assertTrue(memo.add(400, audio.copyOfRange(400, 1_000)))
        assertContentEquals(audio, memo.whole())
        val changed = Wear3PebbleMemo(2, audio.size, wear3Crc32(audio) xor 1, 0, ask = false, chatId = null)
        changed.add(0, audio)
        assertNull(changed.whole())
    }

    @Test
    fun adpcmRoundTripsSpeechClosely() {
        val tone = ShortArray(800) { (sin(it * 2 * PI * 440 / 8_000) * 8_000).toInt().toShort() }
        val decoded = Wear3Adpcm.decode(Wear3Adpcm.encode(tone))
        assertEquals(tone.size, decoded.size)
        // After the coder settles, within a step or so of the original.
        val error = (200 until tone.size).maxOf { abs(tone[it] - decoded[it]) }
        assertTrue(error < 1_500, "error $error")
    }

    @Test
    fun cleanSpeechTakesTheOffsetOutAndRaisesTheLevel() {
        val quiet = ShortArray(1_600) { (300 + (sin(it * 2 * PI * 200 / 8_000) * 100)).toInt().toShort() }
        val clean = wear3CleanSpeech(quiet)
        assertTrue(abs(clean.average()) < 50)
        assertTrue(clean.maxOf { abs(it.toInt()) } > 1_000)
    }

    @Test
    fun speakerAudioIsMono8kSigned8() {
        val stereo48k = ShortArray(48_000 * 2) { (sin((it / 2) * 2 * PI * 300 / 48_000) * 10_000).toInt().toShort() }
        val out = Wear3PebbleSpeakerPcm.forWatch(stereo48k, 48_000, 2)
        assertEquals(8_000, out.size)
        assertTrue(out.maxOf { it.toInt() } in 100..127)
        assertContentEquals(ByteArray(10), Wear3PebbleSpeakerPcm.toSigned8(ShortArray(10)))
    }

    @Test
    fun theWatchsAudioMessagesAreRead() {
        val begin = mapOf<Int, Any>(
            PebbleKeys.TYPE to Wear3PebbleTypes.MEMO_BEGIN, Wear3PebbleKeys.MEMO_ID to 9, Wear3PebbleKeys.AUDIO_TOTAL to 4_000,
            Wear3PebbleKeys.AUDIO_CRC to 77, Wear3PebbleKeys.MEMO_FLAGS to Wear3PebbleAudio.MEMO_ASK, PebbleKeys.ASK_ID to "p1",
        )
        val read = decode(begin)
        assertIs<Wear3PebbleIncoming.MemoBegin>(read)
        assertTrue(read.ask)
        assertEquals("p1", read.askId)
        // Larger than a memo can be: not one.
        assertNull(decode(begin + (Wear3PebbleKeys.AUDIO_TOTAL to Wear3PebbleAudio.MAX_MEMO_BYTES + 1)))
        val data = decode(mapOf(PebbleKeys.TYPE to Wear3PebbleTypes.MEMO_DATA, Wear3PebbleKeys.MEMO_ID to 9, Wear3PebbleKeys.AUDIO_OFFSET to 768, Wear3PebbleKeys.AUDIO to byteArrayOf(1, 2)))
        assertIs<Wear3PebbleIncoming.MemoData>(data)
        assertEquals(768, data.offset)
        assertEquals(Wear3PebbleIncoming.SpeakerPull("p1", 1_024), decode(mapOf(PebbleKeys.TYPE to Wear3PebbleTypes.SPEAKER_PULL, PebbleKeys.ASK_ID to "p1", Wear3PebbleKeys.AUDIO_OFFSET to 1_024)))
        // An ask is PebbleLink's, not these.
        assertNull(decode(mapOf(PebbleKeys.TYPE to PebbleTypes.ASK)))
    }

    @Test
    fun theStatusCarriesTheAudioFlagsUnlessOff() {
        val on = mapOf(PebbleKeys.TYPE to PebbleValue.Num(PebbleTypes.STATUS), PebbleKeys.FLAGS to PebbleValue.Num(PebbleLink.FLAG_CONNECTED))
        val flags = Wear3PebbleAudio.FLAG_SPEAKER or Wear3PebbleAudio.FLAG_MEMOS
        assertEquals(PebbleValue.Num(PebbleLink.FLAG_CONNECTED or flags), Wear3PebbleAudio.withFlags(on, flags)[PebbleKeys.FLAGS])
        assertEquals(PebbleLink.off(), Wear3PebbleAudio.withFlags(PebbleLink.off(), flags))
    }

    @Test
    fun aSpeakerPieceFitsTheWatchsInbox() {
        val dict = Wear3PebbleAudio.speakerData("p".repeat(20), 100_000, ByteArray(Wear3PebbleAudio.SPEAKER_CHUNK), 200_000)
        // Bytes take a 7-byte header like text, without the NUL.
        val size = 1 + dict.values.sumOf { 7 + when (it) { is Int -> 4; is String -> it.length + 1; is ByteArray -> it.size; else -> 0 } }
        assertTrue(size <= PebbleLink.WATCH_INBOX_BYTES)
    }

    private fun decode(dict: Map<Int, Any>) = Wear3PebbleAudio.decode(
        dict[PebbleKeys.TYPE] as? Int,
        { dict[it] as? Int },
        { dict[it] as? String },
        { dict[it] as? ByteArray },
    )
}
