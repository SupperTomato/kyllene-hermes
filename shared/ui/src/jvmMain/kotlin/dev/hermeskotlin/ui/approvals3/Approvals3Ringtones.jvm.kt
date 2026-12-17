package dev.hermeskotlin.ui.approvals3

import androidx.compose.runtime.Composable

/** The desktop isn't rung by the agent: no ringtones to pick. */
@Composable
internal actual fun rememberApprovals3RingtonePicker(onPicked: (String?) -> Unit): ((current: String?) -> Unit)? = null

@Composable
internal actual fun approvals3RingtoneName(uri: String?, fallback: String): String = fallback
