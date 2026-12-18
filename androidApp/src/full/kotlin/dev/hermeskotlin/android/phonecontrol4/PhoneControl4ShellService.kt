package dev.hermeskotlin.android.phonecontrol4

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import androidx.annotation.Keep
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Shell
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.math.max
import kotlin.system.exitProcess

/**
 * Luna's service inside Shizuku's process (phonecontrol4, after xiaoran7/hermes-twin's ShizukuShellUserService, MIT):
 * it runs with the shell's rights, so it does as little as possible. Four calls: an `input` command or the shade
 * ([PhoneControl4Shell.allowed], checked here again), the screen's UI dump, the window in front, a screenshot. It never
 * starts a shell (`sh -c`), every command has a time limit and a cap on what it reads, and Shizuku's destroy ends it.
 * A plain Binder, no AIDL: the four codes below are the whole interface.
 */
@Keep
class PhoneControl4ShellService : Binder {
    @Keep
    constructor() : super()

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == DESTROY) exitProcess(0)
        if (code == IBinder.INTERFACE_TRANSACTION) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(DESCRIPTOR)
        val out = reply ?: return false
        when (code) {
            EXEC -> {
                val argv = data.createStringArrayList().orEmpty()
                val error = exec(argv)
                out.writeNoException()
                out.writeString(error)
            }
            DUMP_UI -> {
                val bytes = dumpUi()
                out.writeNoException()
                out.writeByteArray(bytes)
            }
            WINDOW -> {
                val (app, secure) = runCatching { PhoneControl4Shell.focusedWindow(run(listOf(bin("dumpsys"), "window", "windows"), 8_000, MAX_DUMPSYS).text()) }
                    .getOrDefault(null to null)
                out.writeNoException()
                out.writeString(app)
                out.writeInt(if (secure == null) -1 else if (secure) 1 else 0)
            }
            SCREENCAP -> {
                val bytes = screencap()
                out.writeNoException()
                out.writeByteArray(bytes)
            }
            else -> return super.onTransact(code, data, reply, flags)
        }
        return true
    }

    /** Null when [argv] ran and worked; else why not. */
    private fun exec(argv: List<String>): String? {
        if (!PhoneControl4Shell.allowed(argv)) return "not allowed: ${argv.firstOrNull().orEmpty()}"
        return runCatching {
            val result = run(listOf(bin(argv[0])) + argv.drop(1), 10_000, 64 * 1024)
            when {
                result.timedOut -> "timed out"
                result.code != 0 -> result.text().ifBlank { "exit ${result.code}" }.take(500)
                else -> null
            }
        }.getOrElse { it.message ?: it::class.simpleName }
    }

    /** `uiautomator dump`, gzipped; `ERR:why` when it failed. */
    private fun dumpUi(): ByteArray {
        val file = File("/data/local/tmp/luna_ui_${Process.myPid()}.xml")
        return try {
            var last = "no dump"
            for (attempt in 0..1) {
                file.delete()
                val result = run(listOf(bin("uiautomator"), "dump", file.absolutePath), 12_000, 64 * 1024)
                val said = result.text()
                // The screen was still moving: once more, a moment later.
                if (attempt == 0 && "idle state" in said) {
                    Thread.sleep(300)
                    continue
                }
                if (result.timedOut || !file.exists() || file.length() == 0L) {
                    last = said.ifBlank { "exit ${result.code}" }.take(200)
                    break
                }
                if (file.length() > MAX_XML) return "ERR:the screen's dump is too large".toByteArray()
                val zipped = ByteArrayOutputStream().also { bos -> GZIPOutputStream(bos).use { it.write(file.readBytes()) } }.toByteArray()
                return if (zipped.size > MAX_REPLY) "ERR:the screen's dump is too large".toByteArray() else zipped
            }
            "ERR:$last".toByteArray()
        } catch (e: Exception) {
            "ERR:${e.message ?: e::class.simpleName}".toByteArray()
        } finally {
            file.delete()
        }
    }

    /** `screencap -p` as a JPEG at most 1080 pixels on its long side; empty when it failed. */
    private fun screencap(): ByteArray = runCatching {
        val result = run(listOf(bin("screencap"), "-p"), 15_000, MAX_PNG)
        if (result.code != 0 || result.timedOut || result.cut) return ByteArray(0)
        val png = result.out
        val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return ByteArray(0)
        val edge = max(bitmap.width, bitmap.height)
        val scaled = if (edge > 1080) {
            val f = 1080f / edge
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
        } else bitmap
        for (quality in intArrayOf(70, 50, 35)) {
            val bytes = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            if (bytes.size <= MAX_REPLY) return bytes
        }
        ByteArray(0)
    }.getOrDefault(ByteArray(0))

    private class Result(val code: Int, val out: ByteArray, val err: ByteArray, val timedOut: Boolean, val cut: Boolean) {
        fun text(): String = (out.decodeToString() + "\n" + err.decodeToString()).trim()
    }

    /** [argv] run directly (no shell), stdin closed, [ms] at most, [cap] bytes of its output kept. */
    private fun run(argv: List<String>, ms: Long, cap: Int): Result {
        val process = ProcessBuilder(argv).start()
        try {
            runCatching { process.outputStream.close() }
            val out = Capture(cap)
            val err = Capture(16 * 1024)
            val a = Thread { out.drain(process.inputStream) }.apply { isDaemon = true; start() }
            val b = Thread { err.drain(process.errorStream) }.apply { isDaemon = true; start() }
            val finished = process.waitFor(ms, TimeUnit.MILLISECONDS)
            if (!finished) process.destroyForcibly()
            a.join(500)
            b.join(500)
            return Result(if (finished) process.exitValue() else -1, out.bytes(), err.bytes(), !finished, out.cut)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    private class Capture(private val cap: Int) {
        private val buffer = ByteArrayOutputStream()

        @Volatile
        var cut = false

        fun drain(stream: InputStream) {
            runCatching {
                stream.use { input ->
                    val chunk = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(chunk)
                        if (n < 0) break
                        val room = cap - buffer.size()
                        if (room > 0) buffer.write(chunk, 0, minOf(n, room))
                        if (n > room) cut = true
                    }
                }
            }
        }

        fun bytes(): ByteArray = buffer.toByteArray()
    }

    private fun bin(name: String): String = "/system/bin/$name".takeIf { File(it).exists() } ?: name

    companion object {
        const val DESCRIPTOR = "dev.hermeskotlin.android.phonecontrol4.Shell"
        const val EXEC = IBinder.FIRST_CALL_TRANSACTION
        const val DUMP_UI = IBinder.FIRST_CALL_TRANSACTION + 1
        const val WINDOW = IBinder.FIRST_CALL_TRANSACTION + 2
        const val SCREENCAP = IBinder.FIRST_CALL_TRANSACTION + 3

        /** Shizuku's own code for a user service's destroy (ShizukuApiConstants.USER_SERVICE_TRANSACTION_destroy). */
        const val DESTROY = 16_777_115

        private const val MAX_XML = 4L * 1024 * 1024
        private const val MAX_REPLY = 512 * 1024
        private const val MAX_PNG = 32 * 1024 * 1024
        private const val MAX_DUMPSYS = 2 * 1024 * 1024
    }
}
