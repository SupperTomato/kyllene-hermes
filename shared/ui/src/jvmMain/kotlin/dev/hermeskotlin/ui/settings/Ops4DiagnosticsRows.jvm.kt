package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
internal actual fun rememberOps4DeviceLines(): () -> List<String> = remember {
    {
        listOf(
            "System: ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})",
            "Java: ${System.getProperty("java.version")}",
            "Desktop session: ${System.getenv("XDG_SESSION_TYPE") ?: "unknown"}",
        )
    }
}
