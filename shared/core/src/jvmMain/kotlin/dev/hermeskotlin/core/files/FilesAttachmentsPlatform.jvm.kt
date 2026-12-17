package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.storage.appDataDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

actual val filesAttachmentsPlatformModule: Module = module {
    single<FilesPartFiles> {
        FilesDiskParts(File(appDataDir, "downloads-partial")) { file, name -> filesPublishToDesktopDownloads(file, name) }
    }
}

/** Moves [file] into the user's Downloads folder (the home folder when there's none) under a free name; its path. */
private suspend fun filesPublishToDesktopDownloads(file: File, name: String): String = withContext(Dispatchers.IO) {
    val home = File(System.getProperty("user.home").orEmpty())
    val folder = File(home, "Downloads").takeIf { it.isDirectory } ?: home
    val target = filesFreeFile(folder, name)
    try {
        Files.move(file.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
    } catch (_: Exception) {
        Files.copy(file.toPath(), target.toPath())
    }
    target.absolutePath
}
