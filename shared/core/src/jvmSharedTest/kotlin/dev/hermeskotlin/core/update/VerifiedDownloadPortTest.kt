package dev.hermeskotlin.core.update

import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VerifiedDownloadPortTest {

    private val bytes = ByteArray(200_000) { (it % 251).toByte() }
    private val hex = hexOf(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun source(): File = Files.createTempFile("release", ".apk").toFile().apply { writeBytes(bytes); deleteOnExit() }
    private fun dir(): File = Files.createTempDirectory("updates").toFile().apply { deleteOnExit() }

    @Test
    fun aFileThatMatchesItsDigestIsReady() = runTest {
        val progress = mutableListOf<Int?>()
        var verifying = false
        val out = dir()
        val result = downloadVerified(
            AppUpdate("2.0.0", "page", source().toURI().toString(), sha256 = hex), out,
            onProgress = { progress += it }, onVerifying = { verifying = true },
        )
        val ready = assertIs<VerifiedFile.Ready>(result)
        assertEquals(hex, sha256Of(ready.file))
        assertTrue(verifying)
        assertEquals(100, progress.last())
        assertEquals(progress.distinct(), progress)
        // Asked again, the checked file there is used as it is.
        assertIs<VerifiedFile.Ready>(downloadVerified(AppUpdate("2.0.0", "page", source().toURI().toString(), sha256 = hex), out))
    }

    @Test
    fun theChecksumFileBesideItIsReadWhenThereIsNoDigest() = runTest {
        val sums = Files.createTempFile("release", ".sha256").toFile().apply { writeText("$hex  kyllene-2.0.0.apk\n"); deleteOnExit() }
        val result = downloadVerified(AppUpdate("2.0.0", "page", source().toURI().toString(), checksumUrl = sums.toURI().toString()), dir())
        assertIs<VerifiedFile.Ready>(result)
    }

    @Test
    fun aMismatchIsDeletedAndNothingIsKept() = runTest {
        val out = dir()
        val result = downloadVerified(AppUpdate("2.0.0", "page", source().toURI().toString(), sha256 = "0".repeat(64)), out)
        assertEquals(VerifiedFile.Mismatch, result)
        assertTrue(out.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun noChecksumMeansNoDownload() = runTest {
        val out = dir()
        assertEquals(VerifiedFile.NoChecksum, downloadVerified(AppUpdate("2.0.0", "page", source().toURI().toString()), out))
        assertFalse(out.listFiles().orEmpty().isNotEmpty())
    }
}
