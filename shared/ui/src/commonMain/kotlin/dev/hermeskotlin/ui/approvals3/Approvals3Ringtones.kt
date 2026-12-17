package dev.hermeskotlin.ui.approvals3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Music
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Approvals3PhoneSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.stringResource

/**
 * Opens the phone's ringtone picker on the tone [current] names (null: the phone's own); [onPicked] gets the tone
 * picked, or null for the phone's own. Null where there's no picker (the desktop).
 */
@Composable
internal expect fun rememberApprovals3RingtonePicker(onPicked: (String?) -> Unit): ((current: String?) -> Unit)?

/** A ringtone's name as the phone calls it; [fallback] for none or one it can't read. */
@Composable
internal expect fun approvals3RingtoneName(uri: String?, fallback: String): String

/** Settings › Approvals and calls › Calls: the ringtone for every call from Hermes, then one per bot. */
@Composable
internal fun Approvals3RingtoneRows(phone: Approvals3PhoneSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    // Null: the tone for all calls; a name: that bot's.
    var pickingFor by remember { mutableStateOf<String?>(null) }
    val picker = rememberApprovals3RingtonePicker { tone ->
        val bot = pickingFor
        onUpdate {
            val calls = it.approvals3Phone
            it.copy(
                approvals3Phone = if (bot == null) {
                    calls.copy(callRingtone = tone)
                } else {
                    calls.copy(botRingtones = if (tone == null) calls.botRingtones - bot else calls.botRingtones + (bot to tone))
                },
            )
        }
    } ?: return
    var bots by remember { mutableStateOf<List<Bot>>(emptyList()) }
    LaunchedEffect(Unit) {
        bots = try {
            approvals3Koin<BotsApi>()?.roster()?.bots.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    val phoneTone = stringResource(Res.string.approvals3_ringtone_phone)
    val sameAsAll = stringResource(Res.string.approvals3_ringtone_same)
    Divider()
    NavRow(
        title = stringResource(Res.string.approvals3_ringtone),
        detail = approvals3RingtoneName(phone.callRingtone, phoneTone),
        icon = Lucide.Bell,
        onClick = {
            pickingFor = null
            picker(phone.callRingtone)
        },
    )
    for (bot in bots) {
        Divider()
        NavRow(
            title = stringResource(Res.string.approvals3_ringtone_bot, bot.label),
            detail = approvals3RingtoneName(phone.botRingtones[bot.name], sameAsAll),
            icon = Lucide.Music,
            onClick = {
                pickingFor = bot.name
                picker(phone.botRingtones[bot.name] ?: phone.callRingtone)
            },
        )
    }
}
