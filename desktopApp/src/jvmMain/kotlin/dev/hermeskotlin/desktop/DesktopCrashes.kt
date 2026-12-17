package dev.hermeskotlin.desktop

import dev.hermeskotlin.core.crash.CrashReports
import dev.hermeskotlin.core.crash.FileCrashReports
import dev.hermeskotlin.core.storage.appDataDir
import org.koin.core.Koin
import org.koin.dsl.module
import java.io.File

/**
 * The desktop's last crash, kept in the app's data folder for the next launch to show. Only an error that ends the
 * app is one: the main thread's handler records it (Main.kt), where the app already wrote crash.log. An error on
 * another thread doesn't end a desktop app, so it isn't counted as a crash.
 */
internal object DesktopCrashes {
    val reports: FileCrashReports by lazy {
        FileCrashReports(
            File(appDataDir, "last-crash.json"),
            appVersion = System.getProperty("herald.version").orEmpty(),
            platform = desktopPlatform(System.getProperty("os.name")),
            os = "${System.getProperty("os.name").orEmpty()} ${System.getProperty("os.version").orEmpty()} (${System.getProperty("os.arch").orEmpty()})".trim(),
        )
    }

    /** Records [error], which is ending the app, as the last crash. Never throws. */
    fun record(thread: Thread, error: Throwable) {
        runCatching { reports.record(thread, error) }
    }

    /** The app's graph gets the last crash, for the window to show. */
    fun register(koin: Koin) {
        koin.loadModules(listOf(module { single<CrashReports> { reports } }))
    }
}

/** `linux`, `macos` or `windows`, as backups name a platform. */
internal fun desktopPlatform(osName: String?): String = when {
    osName.orEmpty().startsWith("Mac") -> "macos"
    osName.orEmpty().startsWith("Windows") -> "windows"
    else -> "linux"
}
