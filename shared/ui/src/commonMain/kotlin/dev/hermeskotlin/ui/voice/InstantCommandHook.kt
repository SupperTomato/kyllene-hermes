package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.phone.InstantCommandRunner
import dev.hermeskotlin.core.phone.parseInstantCommand
import dev.hermeskotlin.designsystem.*
import kotlinx.coroutines.CancellationException
import org.koin.mp.KoinPlatform

/**
 * Before words go to Hermes from the voice chat (Talk too) or the assistant panel: a simple phone command in them
 * ("set a timer for 5 minutes", "flashlight on", "call Sam") runs on the phone at once, while Settings › Voice ›
 * Instant phone commands is on. Returns what to say and show, or null to send the words as usual (not a command, the
 * switch off, no runner on this platform, or the phone couldn't do it).
 */
internal suspend fun instantCommandReply(text: String): String? {
    // Approvals and questions waiting, by voice (Settings › Approvals and calls › Answer by voice).
    dev.hermeskotlin.ui.approvals3.approvals3VoiceReply(text)?.let { return it }
    val runner = try {
        KoinPlatform.getKoinOrNull()?.getOrNull<InstantCommandRunner>()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } ?: return null
    if (!runner.enabled()) return null
    val command = parseInstantCommand(text) ?: return null
    return runner.run(command)
}

/** The panel's line for a command that ran on the phone, under its composer. */
@Composable
internal fun InstantCommandNote(note: String?, modifier: Modifier = Modifier) {
    if (note == null) return
    Text(
        note,
        style = Theme[typography][bodySmall],
        color = Theme[colors][textSecondary],
        modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}
