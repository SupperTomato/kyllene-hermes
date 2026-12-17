package dev.hermeskotlin.core.files

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.dsl.module

/** Where this platform keeps partial downloads and how it hands a finished one to the device's Downloads. */
expect val filesAttachmentsPlatformModule: Module

/** The files-attachments area: the gateway file manager and the download queue. */
val filesAttachmentsModule = module {
    includes(filesAttachmentsPlatformModule)
    single { FilesManagerApi(get()) }
    single { FilesDownloads(get(), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
}
