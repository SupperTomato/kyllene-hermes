package dev.hermeskotlin.core.desktop4

import com.jcraft.jsch.ChannelExec
import dev.hermeskotlin.core.reach.ReachStore
import dev.hermeskotlin.core.transport.TransportSsh
import dev.hermeskotlin.core.transport.ssh.SshConnector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * One command on a gateway's SSH host, through an exec channel of a session opened with this device's key and the
 * host key the user trusted ([SshConnector]); the session closes after it. Output past [maxOutputBytes] is dropped.
 */
class HostClipboardSshJvm(private val connector: SshConnector) : HostClipboardSsh {
    override suspend fun run(ssh: TransportSsh, command: String, maxOutputBytes: Int): HostClipboardRun = withTimeout(TIMEOUT_MS) {
        val session = connector.connect(ssh)
        withContext(Dispatchers.IO) {
            try {
                val channel = session.openChannel("exec") as ChannelExec
                channel.setCommand(command)
                channel.setInputStream(null)
                val out = channel.inputStream
                val err = channel.errStream
                channel.connect(CHANNEL_TIMEOUT_MS)
                val output = readCapped(out, maxOutputBytes)
                val error = readCapped(err, 4096)
                while (!channel.isClosed) Thread.sleep(20)
                val code = channel.exitStatus.takeIf { it >= 0 }
                channel.disconnect()
                HostClipboardRun(code, output.decodeToString(), error.decodeToString())
            } finally {
                session.disconnect()
            }
        }
    }

    private fun readCapped(input: InputStream, max: Int): ByteArray {
        val kept = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            val room = max - kept.size()
            if (room > 0) kept.write(buffer, 0, minOf(n, room))
        }
        return kept.toByteArray()
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val CHANNEL_TIMEOUT_MS = 10_000
    }
}

/** The gateway PC's clipboard (core side): the plugin route, and SSH where the platform has it. */
internal fun desktop4CoreDefinitions(): Module = module {
    single { HostClipboardPluginApi(get()) }
    single<HostClipboardSsh> { HostClipboardSshJvm(get<SshConnector>()) }
    single {
        val reach = getOrNull<ReachStore>()
        HostClipboard(get(), getOrNull()) { gateway -> reach?.get(gateway)?.transport?.ssh }
    }
}
