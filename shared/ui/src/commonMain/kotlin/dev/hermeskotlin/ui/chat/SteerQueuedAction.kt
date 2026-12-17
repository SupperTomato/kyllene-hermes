package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Navigation
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import org.jetbrains.compose.resources.stringResource

/**
 * The queued prompt's Steer now, in its long-press menu: the running turn reads it after its current step instead of
 * waiting to end. Null when the gateway doesn't offer it for this prompt. The label is read here, in composition.
 */
@Composable
internal fun steerQueuedMenuItem(onSteerNow: (() -> Unit)?): RowMenuItem? {
    val label = stringResource(Res.string.port2_steer_queued_now)
    return onSteerNow?.let { RowMenuItem(label, Lucide.Navigation, run = it) }
}
