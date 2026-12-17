package dev.hermeskotlin.android.wear3

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.engines.SpeechEngineUsed
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import dev.hermeskotlin.core.voice.wav
import dev.hermeskotlin.core.wear.WatchOutbox
import dev.hermeskotlin.core.wear.WatchRelay
import dev.hermeskotlin.ui.settings.Wear3PendantControl
import dev.hermeskotlin.ui.settings.Wear3PendantFound
import dev.hermeskotlin.ui.settings.Wear3PendantView
import dev.hermeskotlin.ui.settings.Wear3TranscribedBy
import dev.hermeskotlin.wearlink.ReplyPhase
import dev.hermeskotlin.wearlink.ReplyUpdate
import dev.hermeskotlin.wearlink.WatchAsk
import dev.hermeskotlin.wearlink.Wear3PendantButton
import dev.hermeskotlin.wearlink.Wear3PendantCapture
import dev.hermeskotlin.wearlink.Wear3PendantCodec
import dev.hermeskotlin.wearlink.Wear3PendantNodes
import dev.hermeskotlin.wearlink.Wear3PendantOrder
import dev.hermeskotlin.wearlink.Wear3PendantPacket
import dev.hermeskotlin.wearlink.Wear3PendantStatus
import dev.hermeskotlin.wearlink.Wear3PendantUuids
import dev.hermeskotlin.wearlink.WearJson
import dev.hermeskotlin.wearlink.WearPaths
import dev.hermeskotlin.wearlink.wear3PendantBattery
import dev.hermeskotlin.wearlink.wear3PendantCapture
import dev.hermeskotlin.wearlink.wear3PendantTextWrites
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * A Bluetooth voice pendant as a microphone and a reply screen (R3-36-1). Off until it's turned on in Settings ›
 * Connected devices; then the phone keeps a Bluetooth link to the one picked ([Wear3PendantService] holds it), and
 * scans only while the person looks for one there. Only what's said between a press of its button and the release (or
 * the next tap) is kept: decoded on the phone, written down by the speech engine picked in Settings › Voice (the
 * gateway's when that's the one, or the engine can't), and sent as a message to Hermes in the pendant's own chat through
 * the watch relay. The reply and the agent's status go back to its screen when it has one.
 */
@SuppressLint("MissingPermission")
class Wear3Pendants(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val relay: () -> WatchRelay,
    private val engines: () -> SpeechEngines?,
) : WatchOutbox, Wear3PendantControl {

    private val _state = MutableStateFlow(Wear3PendantView())
    override val state: StateFlow<Wear3PendantView> = _state.asStateFlow()

    private var link: Wear3PendantLink? = null
    private var address: String? = null
    private var codec: Wear3PendantCodec = Wear3PendantCodec.Opus

    // The recording, on the Bluetooth thread and the main thread both: under its lock.
    private val capture = Any()
    private var recording = false
    private var order: Wear3PendantOrder? = null
    private var decoder: Wear3OpusDecoder? = null
    private var pcm: ByteArrayOutputStream? = null
    private var startedAt = 0L
    private var limit: Job? = null

    private var chatId: String? = null
    private var askId: String? = null
    private var lastPhase: ReplyPhase? = null
    private val screen = Mutex()

    /** Starts and stops the link as the switch and the picked pendant change. Called once, at app start. */
    fun start() {
        scope.launch(Dispatchers.Main) {
            settings.settings.filterNotNull().map { it.wear3Device }.distinctUntilChanged().collect { device ->
                val wanted = device.pendant && device.pendantAddress != null && bluetoothAllowed()
                if (wanted) Wear3PendantService.start(context) else Wear3PendantService.stop(context)
            }
        }
    }

    /** The service is up: the link to the picked pendant opens. Main thread. */
    internal fun attach() {
        val picked = settings.settings.value?.wear3Device?.pendantAddress ?: return
        if (link != null && address == picked) return
        detach()
        address = picked
        link = Wear3PendantLink(context, picked, events).also { it.open() }
    }

    /** The service is going: the link closes. Main thread. */
    internal fun detach() {
        cancelCapture()
        link?.close()
        link = null
        address = null
        _state.update { it.copy(connected = false, recording = false) }
    }

    private val events = object : Wear3PendantEvents {
        override fun connected(connected: Boolean) {
            _state.update { it.copy(connected = connected) }
            if (connected) scope.launch { status(Wear3PendantStatus.Idle) }
        }

        override fun codec(id: Int) {
            Wear3PendantCodec.of(id)?.let { codec = it }
        }

        override fun audio(bytes: ByteArray) {
            val packet = Wear3PendantPacket.parse(bytes) ?: return
            synchronized(capture) { if (recording) order?.add(packet) }
        }

        override fun button(bytes: ByteArray) {
            val press = Wear3PendantButton.of(bytes) ?: return
            scope.launch(Dispatchers.Main) { act(wear3PendantCapture(press, synchronized(capture) { recording })) }
        }

        override fun battery(bytes: ByteArray) {
            wear3PendantBattery(bytes)?.let { level -> _state.update { it.copy(battery = level) } }
        }
    }

    /** Talk from the phone (Settings, the notification), for a pendant whose button isn't there or isn't known. */
    override fun talk() {
        scope.launch(Dispatchers.Main) { act(wear3PendantCapture(Wear3PendantButton.SingleTap, synchronized(capture) { recording })) }
    }

    private fun act(what: Wear3PendantCapture) {
        when (what) {
            Wear3PendantCapture.Start -> startCapture()
            Wear3PendantCapture.Send -> finishCapture()
            Wear3PendantCapture.Cancel -> cancelCapture()
            Wear3PendantCapture.Nothing -> Unit
        }
    }

    private fun startCapture() {
        if (link == null) return
        synchronized(capture) {
            if (recording) return
            val opus = codec.opus
            val decode = if (opus) runCatching { Wear3OpusDecoder(codec.sampleRate) }.getOrNull() else null
            if (opus && decode == null) {
                _state.update { it.copy(error = Wear3PendantView.ERROR_NO_OPUS) }
                return
            }
            val raw = ByteArrayOutputStream()
            decoder = decode
            pcm = raw
            order = Wear3PendantOrder { frame -> if (decode != null) decode.frame(frame) else raw.write(frame) }
            recording = true
            startedAt = System.currentTimeMillis()
        }
        _state.update { it.copy(recording = true, error = null) }
        limit = scope.launch(Dispatchers.Main) {
            delay(MAX_RECORDING_MS)
            finishCapture()
        }
        scope.launch { status(Wear3PendantStatus.Listening) }
    }

    private fun cancelCapture() {
        limit?.cancel()
        synchronized(capture) {
            recording = false
            order = null
            decoder?.close()
            decoder = null
            pcm = null
        }
        _state.update { it.copy(recording = false) }
        scope.launch { status(Wear3PendantStatus.Idle) }
    }

    private fun finishCapture() {
        limit?.cancel()
        val (audio, rate) = synchronized(capture) {
            if (!recording) return
            recording = false
            order?.finish()
            val decoded = decoder?.let { d -> runCatching { d.finish() }.getOrNull().also { d.close() } } ?: pcm?.toByteArray()
            order = null
            decoder = null
            pcm = null
            decoded to codec.sampleRate
        }
        _state.update { it.copy(recording = false) }
        val node = address?.let(Wear3PendantNodes::of) ?: return
        if (audio == null || audio.size < rate) {
            // Under half a second of 16-bit audio: nothing was said.
            scope.launch { status(Wear3PendantStatus.Idle) }
            return
        }
        val id = UUID.randomUUID().toString()
        askId = id
        lastPhase = null
        scope.launch { status(Wear3PendantStatus.Thinking) }
        // The relay writes it down with the engine picked in Settings › Voice, and sends it in the pendant's chat.
        relay().ask(node, WatchAsk(id = id, chatId = chatId, speak = false, audioType = "audio/wav"), wav(audio, rate, 1))
    }

    override suspend fun send(node: String, path: String, data: ByteArray): Boolean {
        if (path != WearPaths.REPLY) return true
        val update = WearJson.decode<ReplyUpdate>(data) ?: return false
        if (update.askId != askId) return true
        update.chatId?.let { chatId = it }
        val previous = lastPhase
        lastPhase = update.phase
        if (previous == ReplyPhase.Transcribing && update.phase != ReplyPhase.Transcribing) {
            val used = engines()?.lastInput
            _state.update { it.copy(transcribedBy = if (used == null || used == SpeechEngineUsed.Hermes) Wear3TranscribedBy.Gateway else Wear3TranscribedBy.Phone) }
        }
        update.heard?.let { heard -> _state.update { it.copy(heard = heard) } }
        if (update.phase == previous) return true
        when (update.phase) {
            ReplyPhase.Done -> {
                _state.update { it.copy(reply = update.text) }
                if (settings.settings.value?.wear3Device?.pendantReplies != false) text(update.text)
                status(Wear3PendantStatus.Ready)
            }
            ReplyPhase.Failed -> {
                _state.update { it.copy(error = update.error) }
                update.error?.let { if (settings.settings.value?.wear3Device?.pendantReplies != false) text(it) }
                status(Wear3PendantStatus.Error)
            }
            else -> status(Wear3PendantStatus.of(update.phase))
        }
        return true
    }

    /** Voice clips never go: the pendant has no speaker the relay could use. */
    override suspend fun stream(node: String, path: String, data: ByteArray): Boolean = false

    private suspend fun status(status: Wear3PendantStatus) = screen.withLock {
        val open = link?.takeIf { it.hasScreen } ?: return@withLock
        open.write(status.message())
    }

    private suspend fun text(text: String) = screen.withLock {
        val open = link?.takeIf { it.hasScreen } ?: return@withLock
        for (piece in wear3PendantTextWrites(text, open.writeBytes)) if (!open.write(piece)) break
    }

    // Looking for one: only while Settings asks, and never longer than SCAN_MS.

    private var scanning: Job? = null
    private var scanCallback: ScanCallback? = null

    override fun scan() {
        if (!bluetoothAllowed()) return
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner ?: run {
            _state.update { it.copy(error = Wear3PendantView.ERROR_NO_BLUETOOTH) }
            return
        }
        stopScan()
        _state.update { it.copy(scanning = true, found = emptyList(), error = null) }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val found = Wear3PendantFound(result.device.address, runCatching { result.device.name }.getOrNull() ?: result.scanRecord?.deviceName)
                _state.update { now -> if (now.found.any { it.address == found.address }) now else now.copy(found = now.found + found) }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.d(TAG, "Scan failed: $errorCode")
                _state.update { it.copy(scanning = false) }
            }
        }
        scanCallback = callback
        val filters = listOf(Wear3PendantUuids.AUDIO_SERVICE, Wear3PendantUuids.HERMES_SERVICE).map {
            ScanFilter.Builder().setServiceUuid(ParcelUuid.fromString(it)).build()
        }
        runCatching { scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback) }
        scanning = scope.launch(Dispatchers.Main) {
            delay(SCAN_MS)
            stopScan()
        }
    }

    override fun stopScan() {
        scanning?.cancel()
        scanning = null
        scanCallback?.let { callback ->
            runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(callback) }
        }
        scanCallback = null
        _state.update { it.copy(scanning = false) }
    }

    override fun pick(found: Wear3PendantFound) {
        stopScan()
        settings.update { it.copy(wear3Device = it.wear3Device.copy(pendantAddress = found.address, pendantName = found.name)) }
    }

    private fun bluetoothAllowed(): Boolean {
        val needed = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return needed.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    }

    private companion object {
        const val TAG = "Wear3Pendant"
        const val SCAN_MS = 15_000L
        /** A recording ends on its own after a minute. */
        const val MAX_RECORDING_MS = 60_000L
    }
}
