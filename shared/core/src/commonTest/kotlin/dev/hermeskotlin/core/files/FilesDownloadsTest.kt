package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FilesDownloadsTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val file = ByteArray(300) { it.toByte() }

    /** Partial files in memory; a publish keeps the finished bytes by name. */
    private class Parts : FilesPartFiles {
        val files = mutableMapOf<String, ByteArray>()
        val published = mutableMapOf<String, ByteArray>()
        override suspend fun size(id: String) = files[id]?.size?.toLong() ?: 0L
        override suspend fun open(id: String, append: Boolean): FilesPartWriter {
            if (!append) files[id] = ByteArray(0)
            return object : FilesPartWriter {
                override suspend fun write(bytes: ByteArray, count: Int) {
                    files[id] = (files[id] ?: ByteArray(0)) + bytes.copyOf(count)
                }
                override fun close() {}
            }
        }
        override suspend fun delete(id: String) {
            files.remove(id)
        }
        override suspend fun publish(id: String, name: String): String {
            published[name] = files.remove(id) ?: ByteArray(0)
            return "Downloads/$name"
        }
    }

    /** Answers Range requests from [file], or the whole file when [honourRange] is off. */
    private fun engine(asked: MutableList<String?>, honourRange: Boolean = true) = MockEngine { request ->
        val range = request.headers[HttpHeaders.Range]
        asked += range
        val from = range?.removePrefix("bytes=")?.substringBefore('-')?.toInt()
        if (from != null && honourRange) {
            respond(
                file.copyOfRange(from, file.size), HttpStatusCode.PartialContent,
                headersOf(HttpHeaders.ContentRange to listOf("bytes $from-${file.size - 1}/${file.size}")),
            )
        } else {
            respond(file, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, file.size.toString()))
        }
    }

    private suspend fun FilesDownloads.awaitEnd(id: String): FilesDownloadTask = withTimeout(10_000) {
        var task = tasks.value.first { it.id == id }
        while (task.state != FilesDownloadState.Done && task.state != FilesDownloadState.Failed) {
            delay(10)
            task = tasks.value.first { it.id == id }
        }
        task
    }

    @Test
    fun aDownloadCutOffGoesOnFromItsPartialFileAfterARestart() = runBlocking {
        val store = InMemoryKeyValueStore()
        val parts = Parts()
        // The last run had 100 bytes of it when the app was killed.
        val kept = FilesDownloadTask("dl-1", url.value, "work", "/srv/big.bin", "big.bin", total = 300, done = 100, state = FilesDownloadState.Running)
        store.put(FilesDownloads.KEY, dev.hermeskotlin.core.network.HermesJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(FilesDownloadTask.serializer()), listOf(kept)))
        parts.files["dl-1"] = file.copyOfRange(0, 100)
        val asked = mutableListOf<String?>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val downloads = FilesDownloads(createHttpClient(engine(asked)), store, parts, scope)
            downloads.restore()
            val done = downloads.awaitEnd("dl-1")
            assertEquals(FilesDownloadState.Done, done.state)
            assertEquals(listOf<String?>("bytes=100-"), asked)
            assertTrue(file.contentEquals(parts.published.getValue("big.bin")))
            assertEquals("Downloads/big.bin", done.savedTo)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aGatewayThatIgnoresRangeStartsTheFileOver() = runBlocking {
        val parts = Parts().apply { files["dl-2"] = ByteArray(50) { 9 } }
        val store = InMemoryKeyValueStore()
        store.put(FilesDownloads.KEY, dev.hermeskotlin.core.network.HermesJson.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(FilesDownloadTask.serializer()),
            listOf(FilesDownloadTask("dl-2", url.value, null, "/srv/a.bin", "a.bin", state = FilesDownloadState.Queued)),
        ))
        val asked = mutableListOf<String?>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val downloads = FilesDownloads(createHttpClient(engine(asked, honourRange = false)), store, parts, scope)
            downloads.restore()
            assertEquals(FilesDownloadState.Done, downloads.awaitEnd("dl-2").state)
            assertTrue(file.contentEquals(parts.published.getValue("a.bin")))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aNewDownloadIsKeptForTheNextRun() = runBlocking {
        val store = InMemoryKeyValueStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val downloads = FilesDownloads(createHttpClient(engine(mutableListOf())), store, Parts(), scope)
            val task = downloads.enqueue(url, "work", "/srv/c.bin", "c.bin")
            assertEquals(FilesDownloadState.Done, downloads.awaitEnd(task.id).state)
            withTimeout(5_000) { while (store.get(FilesDownloads.KEY)?.contains("\"Done\"") != true) delay(10) }
            assertTrue(store.get(FilesDownloads.KEY)!!.contains("/srv/c.bin"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun theWholeLengthIsReadFromContentRange() {
        assertEquals(1000L, FilesDownloads.totalOf("bytes 100-999/1000"))
        assertEquals(null, FilesDownloads.totalOf("bytes 100-999/*"))
        assertEquals(null, FilesDownloads.totalOf(null))
    }
}
