package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.storage.appDataDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

actual val appearance3PlatformModule: Module = module {
    single<Appearance3FontStore> {
        Appearance3FileFonts(File(appDataDir, "fonts"), CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }
}
