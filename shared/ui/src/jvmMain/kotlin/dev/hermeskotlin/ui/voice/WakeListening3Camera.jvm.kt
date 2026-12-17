package dev.hermeskotlin.ui.voice

import androidx.compose.runtime.Composable

@Composable
actual fun rememberWakeListening3CameraPermission(): MicrophonePermission = MicrophonePermission { _, onGranted -> onGranted() }
