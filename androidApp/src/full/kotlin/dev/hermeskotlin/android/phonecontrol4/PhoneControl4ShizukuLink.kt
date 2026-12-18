package dev.hermeskotlin.android.phonecontrol4

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Parcel
import dev.hermeskotlin.android.BuildConfig
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phonecontrol4.ShizukuState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream

/** The full build has Shizuku (dev.rikka.shizuku, MIT). */
internal fun phoneControl4Shizuku(context: Context): PhoneControl4Shizuku? = PhoneControl4ShizukuLink(context)

/**
 * Luna's link to Shizuku (phonecontrol4, after xiaoran7/hermes-twin's ShizukuManager, MIT): whether Shizuku runs and lets
 * Luna in, and its service ([PhoneControl4ShellService]) bound in Shizuku's process only while screen control uses it.
 * Shizuku runs with the shell's rights; the service takes only PhoneControl4Shell's commands.
 */
internal class PhoneControl4ShizukuLink(private val context: Context) : PhoneControl4Shizuku {
    private val bindLock = Mutex()

    @Volatile
    private var service: IBinder? = null

    @Volatile
    private var connection: ServiceConnection? = null

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(context.packageName, PhoneControl4ShellService::class.java.name))
            .tag("luna_phonecontrol4")
            .daemon(false)
            .processNameSuffix("phonecontrol4")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    override fun state(): ShizukuState {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) return if (installed()) ShizukuState.NotRunning else ShizukuState.NotInstalled
        if (runCatching { Shizuku.isPreV11() }.getOrDefault(true)) return ShizukuState.TooOld
        val granted = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        return if (granted) ShizukuState.Ready else ShizukuState.NeedsPermission
    }

    override fun requestPermission() {
        if (state() == ShizukuState.NeedsPermission) runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    private fun installed(): Boolean = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(SHIZUKU_APP, 0)
        true
    }.getOrDefault(false)

    /** Shizuku's service, bound on first use (8 s at most). */
    private suspend fun binder(): IBinder {
        service?.takeIf { it.isBinderAlive }?.let { return it }
        return bindLock.withLock {
            service?.takeIf { it.isBinderAlive }?.let { return@withLock it }
            if (state() != ShizukuState.Ready) throw PhoneToolException("Shizuku isn't ready (it isn't running, or Luna isn't allowed in it).")
            val ready = CompletableDeferred<IBinder?>()
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    service = binder?.takeIf { it.pingBinder() }
                    ready.complete(service)
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    service = null
                    ready.complete(null)
                }
            }
            connection = conn
            runCatching { Shizuku.bindUserService(args, conn) }.onFailure {
                throw PhoneToolException("Shizuku couldn't start Luna's service: ${it.message ?: it::class.simpleName}")
            }
            withTimeoutOrNull(BIND_MS) { ready.await() } ?: throw PhoneToolException("Shizuku didn't start Luna's service in time.")
        }
    }

    private suspend fun <T> call(code: Int, write: (Parcel) -> Unit, read: (Parcel) -> T): T = withContext(Dispatchers.IO) {
        val binder = binder()
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(PhoneControl4ShellService.DESCRIPTOR)
            write(data)
            if (!binder.transact(code, data, reply, 0)) throw PhoneToolException("Luna's Shizuku service didn't answer.")
            reply.readException()
            read(reply)
        } catch (e: PhoneToolException) {
            throw e
        } catch (e: Exception) {
            service = null
            throw PhoneToolException("Luna's Shizuku service stopped: ${e.message ?: e::class.simpleName}")
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    override suspend fun exec(argv: List<String>): String? =
        call(PhoneControl4ShellService.EXEC, { it.writeStringList(argv) }, { it.readString() })

    override suspend fun dumpUi(): String {
        val bytes = call(PhoneControl4ShellService.DUMP_UI, {}, { it.createByteArray() }) ?: ByteArray(0)
        if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            return withContext(Dispatchers.Default) {
                val out = ByteArrayOutputStream()
                GZIPInputStream(ByteArrayInputStream(bytes)).use { gz ->
                    val chunk = ByteArray(16 * 1024)
                    while (true) {
                        val n = gz.read(chunk)
                        if (n < 0) break
                        out.write(chunk, 0, n)
                        if (out.size() > MAX_XML) throw PhoneToolException("The screen's dump is too large to read.")
                    }
                }
                out.toString(Charsets.UTF_8.name())
            }
        }
        throw PhoneToolException("Shizuku couldn't read the screen: ${bytes.decodeToString().removePrefix("ERR:").take(200).ifBlank { "no answer" }}")
    }

    override suspend fun focusedWindow(): Pair<String?, Boolean?> = call(PhoneControl4ShellService.WINDOW, {}, { reply ->
        val app = reply.readString()
        val secure = when (reply.readInt()) {
            1 -> true
            0 -> false
            else -> null
        }
        app to secure
    })

    override suspend fun screencap(): ByteArray = call(PhoneControl4ShellService.SCREENCAP, {}, { it.createByteArray() }) ?: ByteArray(0)

    override fun release() {
        val conn = connection ?: return
        connection = null
        service = null
        runCatching { Shizuku.unbindUserService(args, conn, true) }
    }

    private companion object {
        const val SHIZUKU_APP = "moe.shizuku.privileged.api"
        const val REQUEST_CODE = 0x4c34
        const val BIND_MS = 8_000L
        const val MAX_XML = 4 * 1024 * 1024
    }
}
