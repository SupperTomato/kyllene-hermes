package dev.hermeskotlin.core.appearance3

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

actual val appearance3PlatformModule: Module = module {
    single<Appearance3FontStore> {
        Appearance3FileFonts(File(androidContext().filesDir, "fonts"), CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }
}
