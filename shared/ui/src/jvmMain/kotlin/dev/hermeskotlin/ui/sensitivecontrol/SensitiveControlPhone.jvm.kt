package dev.hermeskotlin.ui.sensitivecontrol

import androidx.compose.runtime.Composable

/** The desktop has no keyboard service, volume keys or Termux. */
@Composable
actual fun rememberSensitiveControlPhone(): SensitiveControlPhone? = null

@Composable
actual fun rememberSensitiveTermuxRunner(): SensitiveTermuxRunner? = null
