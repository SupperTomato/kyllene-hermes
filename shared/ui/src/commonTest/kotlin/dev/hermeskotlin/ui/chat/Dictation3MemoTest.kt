package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.ui.voice.MemoWords
import dev.hermeskotlin.ui.voice.VoiceMemo
import dev.hermeskotlin.ui.voice.VoiceMemoEnd
import dev.hermeskotlin.ui.voice.VoiceMemoNotice
import dev.hermeskotlin.ui.voice.VoiceMemos
import dev.hermeskotlin.ui.voice.dictation3WavMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A [millis] long 16 kHz mono 16-bit WAV of silence. */
internal fun dictation3TestWav(millis: Long): ByteArray {
    val data = (16_000 * 2 * millis / 1000).toInt()
    val out = ByteArray(44 + data)
    fun put(at: Int, text: String) = text.encodeToByteArray().copyInto(out, at)
    fun int(at: Int, value: Int) { for (i in 0..3) out[at + i] = (value shr (8 * i)).toByte() }
    fun short(at: Int, value: Int) { for (i in 0..1) out[at + i] = (value shr (8 * i)).toByte() }
    put(0, "RIFF"); int(4, 36 + data); put(8, "WAVE"); put(12, "fmt "); int(16, 16); short(20, 1); short(22, 1)
    int(24, 16_000); int(28, 32_000); short(32, 2); short(34, 16); put(36, "data"); int(40, data)
    return out
}

@OptIn(ExperimentalCoroutinesApi::class)
class Dictation3MemoTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val chat = Dictation3TestChat(dispatcher)
    private val first = ChatTarget(chat.gateway, "s1", "First")

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() {
        chat.close()
        Dispatchers.resetMain()
    }

    @Test
    fun aWavSaysHowLongItPlays() {
        assertEquals(2_500L, dictation3WavMillis(dictation3TestWav(2_500)))
        assertEquals(0L, dictation3WavMillis("not audio".encodeToByteArray()))
    }

    @Test
    fun aHeldMemoIsKeptAndASlipIsNot() = runTest(dispatcher) {
        val taken = mutableListOf<VoiceMemo>()
        var busy = false
        val memos = VoiceMemos(chat.recorder, chat.scope, busy = { busy }) { taken += it }
        assertTrue(memos.start())
        assertTrue(memos.state.value.recording)
        assertEquals(listOf(0.5f), memos.state.value.levels)
        memos.finish(VoiceMemoEnd.Send)
        assertEquals(1, chat.recorder.finished)
        chat.recorder.give(Recording(dictation3TestWav(2_000), "audio/wav", heardSpeech = true))
        runCurrent()
        val memo = taken.single()
        assertEquals(VoiceMemoEnd.Send, memo.end)
        assertEquals(2_000L, memo.millis)
        assertFalse(memos.state.value.recording)

        // Under a second: a slip, said so, nothing kept.
        assertTrue(memos.start())
        memos.finish(VoiceMemoEnd.Attach)
        chat.recorder.give(Recording(dictation3TestWav(400), "audio/wav", heardSpeech = false))
        runCurrent()
        assertEquals(1, taken.size)
        assertEquals(VoiceMemoNotice.TooShort, memos.state.value.notice)

        // Dictation has the microphone: nothing starts.
        busy = true
        assertFalse(memos.start())
        assertEquals(VoiceMemoNotice.Busy, memos.state.value.notice)
    }

    @Test
    fun slidUpItLocksAndSlidBackItsGone() = runTest(dispatcher) {
        val taken = mutableListOf<VoiceMemo>()
        val memos = VoiceMemos(chat.recorder, chat.scope, busy = { false }) { taken += it }
        memos.start()
        memos.lock()
        assertTrue(memos.state.value.locked)
        memos.cancel()
        runCurrent()
        assertFalse(memos.state.value.recording)
        assertTrue(taken.isEmpty())
    }

    @Test
    fun aMemoGoesInTheTrayWithItsWordsInTheMessage() = runTest(dispatcher) {
        chat.transcript = "pick up the parcel"
        val vm = chat.viewModel()
        vm.open(first)
        runCurrent()
        val d3 = assertNotNull(vm.dictation3)
        val memos = assertNotNull(d3.memos)
        memos.start()
        memos.finish(VoiceMemoEnd.Attach)
        chat.recorder.give(Recording(dictation3TestWav(3_000), "audio/wav", heardSpeech = true))
        runCurrent()
        val file = vm.attachments.value.single()
        assertEquals("audio/wav", file.mimeType)
        assertTrue(file.name.startsWith("voice-memo-") && file.name.endsWith(".wav"))
        assertEquals("pick up the parcel", vm.composer.text.toString())
        val staged = assertNotNull(d3.memoTray).staged.first { it.singleOrNull()?.words == MemoWords.Written }
        assertEquals(3_000L, staged.single().millis)
        assertEquals(1, chat.requests.count { it == "/api/audio/transcribe" })

        // Written down once: asking again puts the same words back without another upload.
        d3.memoTray!!.transcribe(file.id)
        runCurrent()
        assertEquals(1, chat.requests.count { it == "/api/audio/transcribe" })

        // Taken out of the tray, it's gone from the memos too.
        vm.removeAttachment(file.id)
        runCurrent()
        assertTrue(d3.memoTray!!.staged.value.isEmpty())
    }

    @Test
    fun aFailedTranscriptionWaitsForRetryAndIsNotSent() = runTest(dispatcher) {
        chat.transcript = null
        val vm = chat.viewModel { it.copy(dictation3 = it.dictation3.copy(memoSendOnRelease = true)) }
        chat.connect()
        vm.open(first)
        vm.state.first { it.runtimeSessionId == "rt1" }
        val d3 = assertNotNull(vm.dictation3)
        d3.memos!!.start()
        d3.memos!!.finish(VoiceMemoEnd.Send)
        chat.recorder.give(Recording(dictation3TestWav(1_500), "audio/wav", heardSpeech = true))
        runCurrent()
        assertEquals(MemoWords.Failed, d3.memoTray!!.staged.value.single().words)
        assertFalse("prompt.submit" in chat.methods())
        assertEquals(1, vm.attachments.value.size)

        chat.transcript = "call mum"
        d3.memoTray!!.transcribe(vm.attachments.value.single().id)
        runCurrent()
        assertEquals("call mum", vm.composer.text.toString())
        // A retry after the send was given up leaves it for Send.
        assertFalse("prompt.submit" in chat.methods())
    }

    @Test
    fun letGoToSendItGoesOnceItsWordsAreIn() = runTest(dispatcher) {
        chat.transcript = "on my way"
        val vm = chat.viewModel()
        chat.connect()
        vm.open(first)
        vm.state.first { it.runtimeSessionId == "rt1" }
        val d3 = assertNotNull(vm.dictation3)
        d3.memos!!.start()
        d3.memos!!.finish(VoiceMemoEnd.Send)
        chat.recorder.give(Recording(dictation3TestWav(1_500), "audio/wav", heardSpeech = true))
        runCurrent()
        // The recording itself went as a file, with its words.
        assertTrue("file.attach" in chat.methods())
        assertTrue("prompt.submit" in chat.methods())
        assertTrue(chat.sent.last { "\"prompt.submit\"" in it }.contains("on my way"))
        assertEquals("", vm.composer.text.toString())
        assertTrue(vm.attachments.value.isEmpty())
        assertNull(vm.attachmentError.value)
    }
}
