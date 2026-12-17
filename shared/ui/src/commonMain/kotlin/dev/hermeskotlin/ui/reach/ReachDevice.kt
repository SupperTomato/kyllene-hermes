package dev.hermeskotlin.ui.reach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BatteryWarning
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.reach.ReachBatteryAdvice
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import org.jetbrains.compose.resources.stringResource

/**
 * What the phone allows the app, as the setup doctor and the battery row read it. A null is something this platform
 * doesn't have or can't tell (all of it on the desktop). Read again each time the app comes back to the front.
 */
class ReachDeviceState(
    val notificationsAllowed: Boolean? = null,
    val batteryUnrestricted: Boolean? = null,
    val microphoneAllowed: Boolean? = null,
    val batteryAdvice: ReachBatteryAdvice? = null,
)

@Composable
internal expect fun rememberReachDeviceState(): ReachDeviceState

/** Opens where this app's battery use is set (App info › Battery on Android); null where there's none. */
@Composable
internal expect fun rememberReachBatterySettings(): (() -> Unit)?

/** Opens this app's notification settings; null where there are none. */
@Composable
internal expect fun rememberReachNotificationSettings(): (() -> Unit)?

/** The words for the phone maker's own background rules. */
@Composable
internal fun reachBatteryAdviceText(advice: ReachBatteryAdvice?): String = when (advice) {
    ReachBatteryAdvice.Samsung -> stringResource(Res.string.reach_battery_samsung)
    ReachBatteryAdvice.Xiaomi -> stringResource(Res.string.reach_battery_xiaomi)
    ReachBatteryAdvice.Plain, null -> stringResource(Res.string.reach_battery_plain)
}

/**
 * Settings › Notifications (phone): whether Android may put the app to sleep in the background, with the way to stop
 * it. Samsung's One UI puts apps to sleep even with a notification showing, which delays replies, approvals and
 * scheduled-job notices. Shown only while the app isn't exempt.
 */
@Composable
fun ReachBatteryRow() {
    val state = rememberReachDeviceState()
    val open = rememberReachBatterySettings() ?: return
    if (state.batteryUnrestricted != false) return
    Divider()
    NavRow(
        title = stringResource(Res.string.reach_battery_title),
        detail = reachBatteryAdviceText(state.batteryAdvice),
        icon = Lucide.BatteryWarning,
        onClick = open,
    )
}

/** The advice as a short block, for the doctor. */
@Composable
internal fun ReachBatteryAdviceBlock(advice: ReachBatteryAdvice?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier) {
        Text(reachBatteryAdviceText(advice), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
    }
}
