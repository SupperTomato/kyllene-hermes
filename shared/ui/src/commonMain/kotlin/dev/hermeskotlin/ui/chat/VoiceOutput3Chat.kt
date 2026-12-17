package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.settings.withVoiceOutput3
import dev.hermeskotlin.ui.voice.ReadAloudMiniPlayer
import dev.hermeskotlin.ui.voice.ReadAloudState
import org.koin.mp.KoinPlatform

/**
 * What read aloud shows above the composer (round 3): the player while a reply is read ([ReadAloudMiniPlayer]). Its
 * speed is kept in Settings as read aloud's speed. Called from ChatScreen with one line.
 */
@Composable
internal fun VoiceOutput3ChatStrip(actions: ChatActions, readAloud: ReadAloudState) {
    val player = actions.readAloudPlayer ?: return
    val progress by player.progress.collectAsState()
    val prefs = LocalAppSettings.current
    val store = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull() }
    ReadAloudMiniPlayer(
        progress = progress,
        paused = readAloud.paused,
        followAlong = prefs.voiceOutput3.followAlong,
        onPause = actions::pauseReading,
        onResume = actions::resumeReading,
        onStop = actions::stopReading,
        onSkip = player::skipBy,
        onLines = player::skipLines,
        onSeek = player::seekTo,
        onSpeed = { speed ->
            if (player.setSpeed(speed)) store?.update { s -> s.withVoiceOutput3 { it.copy(readAloudSpeed = speed) } }
        },
    )
}
