package dev.hermeskotlin.core.files

import org.koin.dsl.module

/** The files-attachments area's gateway file manager. */
val filesAttachmentsModule = module {
    single { FilesManagerApi(get()) }
}
