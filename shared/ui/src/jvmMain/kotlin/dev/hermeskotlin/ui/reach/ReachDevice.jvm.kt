package dev.hermeskotlin.ui.reach

import androidx.compose.runtime.Composable

/** The desktop has no app permissions or battery rules for the doctor to check. */
@Composable
internal actual fun rememberReachDeviceState(): ReachDeviceState = ReachDeviceState()

@Composable
internal actual fun rememberReachBatterySettings(): (() -> Unit)? = null

@Composable
internal actual fun rememberReachNotificationSettings(): (() -> Unit)? = null
