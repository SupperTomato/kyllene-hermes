package dev.hermeskotlin.core.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Partial downloads as `<id>.part` files in [dir] (the app's own storage), handed to the device's Downloads by
 * [publisher] once whole: it gets the finished file and the name to give it, and says where it went.
 */
class FilesDiskParts(
    private val dir: File,
    private val publisher: suspend (File, String) -> String,
) : FilesPartFiles {

    private fun file(id: String) = File(dir, "${id.filter { it.isLetterOrDigit() || it == '-' }}.part")

    override suspend fun size(id: String): Long = withContext(Dispatchers.IO) { file(id).takeIf { it.isFile }?.length() ?: 0L }

    override suspend fun open(id: String, append: Boolean): FilesPartWriter = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val out = FileOutputStream(file(id), append)
        object : FilesPartWriter {
            override suspend fun write(bytes: ByteArray, count: Int) = withContext(Dispatchers.IO) { out.write(bytes, 0, count) }

            override fun close() = out.close()
        }
    }

    override suspend fun delete(id: String) {
        withContext(Dispatchers.IO) { file(id).delete() }
    }

    override suspend fun publish(id: String, name: String): String {
        val part = file(id)
        val where = publisher(part, name)
        withContext(Dispatchers.IO) { part.delete() }
        return where
    }
}

/** [name] made safe as a file name on this device: no folders, nothing a file system turns down. */
fun filesSafeFileName(name: String): String =
    name.substringAfterLast('/').substringAfterLast('\\').filter { it >= ' ' && it !in "<>:\"|?*" }.trim().trim('.').ifEmpty { "download" }

/** A file in [folder] called [name], or `name (2).ext` and on when that's taken. */
fun filesFreeFile(folder: File, name: String): File {
    val safe = filesSafeFileName(name)
    var candidate = File(folder, safe)
    var n = 2
    val stem = safe.substringBeforeLast('.', safe)
    val ext = safe.substringAfterLast('.', "").let { if (it.isEmpty() || it == safe) "" else ".$it" }
    while (candidate.exists()) candidate = File(folder, "$stem ($n)$ext").also { n++ }
    return candidate
}
