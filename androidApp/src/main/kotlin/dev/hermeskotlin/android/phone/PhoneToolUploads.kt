package dev.hermeskotlin.android.phone

import android.content.Context
import android.net.Uri
import dev.hermeskotlin.core.chat.AttachmentReader
import dev.hermeskotlin.core.chat.AttachmentSource
import dev.hermeskotlin.core.chat.AttachmentUploadException
import dev.hermeskotlin.core.chat.AttachmentUploads
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.phone.PhoneToolException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

/**
 * Puts a file the camera or the recorder made on the gateway the phone is connected to, where the agent can read it
 * (`POST /api/files/upload-stream`, the way large attachments go). It lands in Kyllene's uploads folder in the gateway
 * user's home, which is cleared after a week, as attachments' are. Returns the path on the gateway.
 */
class PhoneToolUploads(
    private val context: Context,
    private val connection: GatewayConnection,
    private val uploads: AttachmentUploads,
) {
    suspend fun upload(uri: Uri, name: String, mimeType: String): String {
        val gateway = (connection.state.value as? ConnectionState.Connected)?.gateway
            ?: throw PhoneToolException("The phone lost its connection to the gateway, so the file stayed on the phone.")
        val size = withContext(Dispatchers.IO) {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }?.takeIf { it >= 0 } ?: throw PhoneToolException("The phone couldn't read the file it made.")
        val source = AttachmentSource(size) {
            val stream = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri) }
                ?: throw AttachmentUploadException("Couldn't read $name.")
            StreamReader(stream)
        }
        val attachment = OutgoingAttachment(id = uri.toString(), name = name, mimeType = mimeType, bytes = ByteArray(0), source = source)
        return try {
            uploads.stage(gateway, attachment).path
        } catch (e: AttachmentUploadException) {
            throw PhoneToolException("${e.message} The file is still on the phone.")
        }
    }

    private class StreamReader(private val stream: InputStream) : AttachmentReader {
        override suspend fun read(buffer: ByteArray): Int = withContext(Dispatchers.IO) { stream.read(buffer) }

        override fun close() = stream.close()
    }
}
