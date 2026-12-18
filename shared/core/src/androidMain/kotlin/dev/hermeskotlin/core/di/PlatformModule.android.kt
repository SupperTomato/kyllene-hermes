package dev.hermeskotlin.core.di

import dev.hermeskotlin.core.auth.LoopbackHttpReceiver
import dev.hermeskotlin.core.backup.AesGcmBackupCipher
import dev.hermeskotlin.core.backup.BackupCipher
import dev.hermeskotlin.core.backup.BackupDevice
import dev.hermeskotlin.core.backup.BackupDeviceChecks
import dev.hermeskotlin.core.backup.backupFileStamp
import dev.hermeskotlin.core.settings.BlobFile
import dev.hermeskotlin.core.auth.LoopbackReceiver
import dev.hermeskotlin.core.cache.KeystoreSealer
import dev.hermeskotlin.core.cache.Sealer
import dev.hermeskotlin.core.cache.offlineDatabase
import dev.hermeskotlin.core.connection.AndroidNetworkChanges
import dev.hermeskotlin.core.connection.NetworkChanges
import dev.hermeskotlin.core.gateway.MtlsAppContext
import dev.hermeskotlin.core.gateway.AndroidLocalNetwork
import dev.hermeskotlin.core.gateway.LocalNetwork
import dev.hermeskotlin.core.network.AndroidDeviceNetwork
import dev.hermeskotlin.core.network.DeviceNetwork
import dev.hermeskotlin.core.settings.WallpaperStore
import dev.hermeskotlin.core.storage.FileBlobFile
import dev.hermeskotlin.core.storage.EncryptedKeyValueStore
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.voice.AndroidDeviceDictation
import dev.hermeskotlin.core.voice.AndroidLiveCall
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.DeviceLock
import android.app.KeyguardManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import dev.hermeskotlin.core.voice.AndroidSpeechPlayer
import dev.hermeskotlin.core.voice.ChatAudioRoute
import dev.hermeskotlin.core.voice.ReadAloudVoices
import dev.hermeskotlin.core.voice.FileReadAloudVoices
import dev.hermeskotlin.core.voice.LiveCalls
import dev.hermeskotlin.core.voice.AndroidVoiceRecorder
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.settings.deviceSpeechTuning
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module
import java.io.File

actual val platformModule: Module = module {
    single<KeyValueStore> { EncryptedKeyValueStore(androidContext()) }
    single<DeviceNetwork> { AndroidDeviceNetwork(androidContext()) }
    single<LocalNetwork> { AndroidLocalNetwork(androidContext()) }
    single<NetworkChanges> { AndroidNetworkChanges(androidContext()) }
    // The gateway engine's KeyChain lookup needs an application context at handshake time.
    single<Unit>(createdAtStart = true) { MtlsAppContext.context = androidContext() }
    // The browser sign-in comes back through this link; the app's manifest gives it to LunaActivity.
    single<LoopbackReceiver> { LoopbackHttpReceiver("${androidContext().packageName}:/signed-in") }
    single { WallpaperStore(FileBlobFile(File(androidContext().filesDir, "wallpaper.jpg")), get()) }
    single { dev.hermeskotlin.core.proactive.ProactiveFiles { name -> FileBlobFile(File(File(androidContext().filesDir, "mini-apps"), name)) } }
    single { dev.hermeskotlin.core.settings.AppMarkStore(FileBlobFile(File(androidContext().filesDir, "app-mark.png")), get()) }
    // Gateway dictations' recordings, kept until they're written down (Retry and Delete over the composer).
    single { dev.hermeskotlin.core.voice.DictationClips(dev.hermeskotlin.core.voice.DictationClipStore({ FileBlobFile(File(File(androidContext().filesDir, "dictation-clips"), "$it.wav")) }, get())) }
    // Round 3's notes inbox, each recording in a file of its own; on the device only.
    single { dev.hermeskotlin.core.voice.VoiceNotesInbox({ FileBlobFile(File(File(androidContext().filesDir, "voice-notes"), "$it.wav")) }, get()) }
    // Dictations kept to review with their recordings (Settings › Voice, off); on the device only.
    single { dev.hermeskotlin.core.voice.DictationReviewStore({ FileBlobFile(File(File(androidContext().filesDir, "dictation-review"), "$it.wav")) }, get()) }
    // The voice message being recorded in parts, kept until it's sent or discarded.
    single { dev.hermeskotlin.core.voice.VoiceDraftStore(FileBlobFile(File(androidContext().filesDir, "voice-draft.pcm")), get()) }
    // Live notes kept on the device until cleared; private storage, out of backups and sync (LiveNotesKeep.kt).
    single { dev.hermeskotlin.core.livenotes.LiveNotesStore(FileBlobFile(File(androidContext().filesDir, "live-notes.json"))) }
    // The recorder opens the call microphone while the player holds a chained chat's call routing (#408).
    single { ChatAudioRoute() }
    factory<VoiceRecorder> { val voice4 = dev.hermeskotlin.core.voice.voice4SettingsOf(getKoin()); AndroidVoiceRecorder(route = get(), context = androidContext(), neuralTurns = getOrNull(), voiceMatch = getOrNull(), silentMicFallback = { voice4().silentHeadsetMicFallback }) }
    single<SpeechPlayer> {
        // The phone's own voice speaks as Settings › Voice says, read at each reply.
        val koin = getKoin()
        AndroidSpeechPlayer(androidContext(), get(), tuning = { koin.getOrNull<dev.hermeskotlin.core.settings.SettingsStore>()?.settings?.value?.let { it.deviceSpeechTuning } ?: dev.hermeskotlin.core.voice.DeviceSpeechTuning() })
    }
    // The phone's own voice as clips, for the watch and the car where This phone's Kokoro can't voice a reply (voicefix4).
    single<dev.hermeskotlin.core.voice.PhoneVoiceClips> {
        val koin = getKoin()
        dev.hermeskotlin.core.voice.AndroidPhoneVoiceClips(androidContext(), tuning = { koin.getOrNull<dev.hermeskotlin.core.settings.SettingsStore>()?.settings?.value?.let { it.deviceSpeechTuning } ?: dev.hermeskotlin.core.voice.DeviceSpeechTuning() })
    }
    single<dev.hermeskotlin.core.voice.DeviceSpeechSetup> { dev.hermeskotlin.core.voice.AndroidDeviceSpeechSetup(androidContext()) }
    single<ReadAloudVoices> { FileReadAloudVoices(File(androidContext().cacheDir, "read-aloud")) }
    // One per screen, like the recorder: the chat and the assistant panel each stop only their own.
    factory<DeviceDictation> {
        // The recognizer Settings › Voice picked (SpeechRecognizerServices.kt).
        val settings = getOrNull<dev.hermeskotlin.core.settings.SettingsStore>()
        AndroidDeviceDictation(
            androidContext(),
            { dev.hermeskotlin.core.voice.engines.SpeechRecognizerChoice.of(settings?.settings?.value ?: dev.hermeskotlin.core.settings.AppSettings()) },
            // Settings › Voice › Catch the first words (PreBufferedMic).
            preBuffer = { settings?.settings?.value?.wakeListening3?.preBufferMic == true },
        )
    }
    single { LiveCalls { AndroidLiveCall(androidContext()) } }
    single {
        val keyguard = androidContext().getSystemService(KeyguardManager::class.java)
        DeviceLock { keyguard?.isKeyguardLocked == true }
    }
    single { offlineDatabase(androidContext()) }
    single<Sealer> { KeystoreSealer(get()) }
    // Live call transcripts, kept by verified account, gateway and session, in their own sealed database.
    single { dev.hermeskotlin.core.voice.liveTranscriptDatabase(androidContext()) }
    single { dev.hermeskotlin.core.voice.liveCallTranscripts(get(), get(), get()) }
    single<BackupCipher> { AesGcmBackupCipher() }
    single {
        val context = androidContext()
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        BackupDevice(platform = "android", appVersion = version ?: "unknown", name = { Build.MODEL.orEmpty() }, fileStamp = ::backupFileStamp)
    }
    single<BackupDeviceChecks> {
        val context = androidContext()
        object : BackupDeviceChecks {
            // The same check as the App lock switch in Settings, read each time: a lock may have been set up since.
            override fun hasScreenLock() = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
            override fun notificationsAllowed() = NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }
    single<BlobFile>(named(UNDO_WALLPAPER_FILE)) { FileBlobFile(File(androidContext().filesDir, "wallpaper-undo.jpg")) }
}
