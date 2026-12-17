package dev.hermeskotlin.ui.voice

import androidx.compose.runtime.Composable

/** Asks for the camera (Look to talk) where the platform asks; the desktop has no Look to talk and asks nobody. */
@Composable
expect fun rememberWakeListening3CameraPermission(): MicrophonePermission
