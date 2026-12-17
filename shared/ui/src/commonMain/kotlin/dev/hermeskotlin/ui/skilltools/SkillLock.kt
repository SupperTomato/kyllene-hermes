package dev.hermeskotlin.ui.skilltools

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.LockOpen
import com.composables.icons.lucide.Lucide
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** A skill row's lock: closed (accent) while the agent may not edit the skill, open otherwise; a tap flips it. */
@Composable
fun SkillLockButton(name: String, locked: Boolean, onToggle: () -> Unit) {
    IconButton(
        if (locked) Lucide.Lock else Lucide.LockOpen,
        contentDescription = stringResource(if (locked) Res.string.st3_lock_unlock else Res.string.st3_lock_lock, name),
        onClick = onToggle,
        tint = if (locked) Theme[colors][accent] else Theme[colors][textTertiary],
    )
}
