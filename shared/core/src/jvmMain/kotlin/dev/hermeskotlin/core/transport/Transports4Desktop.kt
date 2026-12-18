package dev.hermeskotlin.core.transport

import org.koin.core.module.Module

/** The desktop: SSH and the relay; no built-in tailnet node (the computer runs the tailnet's own app). */
actual val transports4CoreModule: Module = transports4Definitions(model = "desktop") { NoTailnetNode }
