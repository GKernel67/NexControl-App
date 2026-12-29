package com.nexcontrol.protocol.ssh

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.PTYMode
import net.schmizz.sshj.connection.channel.direct.Session
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** An authenticated SSH connection that can host several shells and exec channels. */
class SshConnection internal constructor(
    private val client: SSHClient,
    val endpoint: SshEndpoint,
    private val io: CoroutineDispatcher,
) : Closeable {

    val isConnected: Boolean get() = client.isConnected && client.isAuthenticated

    suspend fun openShell(terminalType: String, size: PtySize): SshShell = withContext(io) {
        try {
            val session = client.startSession()
            // Servers commonly reject environment variables (AcceptEnv); that is not an error.
            runCatching { session.setEnvVar("LANG", "en_US.UTF-8") }
            session.allocatePTY(terminalType, size.columns, size.rows, size.widthPixels, size.heightPixels, PTY_MODES)
            SshShell(session, session.startShell(), io)
        } catch (e: Throwable) {
            throw SshErrors.translate(e, endpoint.host)
        }
    }

    /**
     * Runs a non-interactive command. Output is capped at [maxOutputBytes] per stream so a chatty
     * command cannot exhaust memory.
     */
    suspend fun exec(command: String, timeoutMillis: Long = DEFAULT_EXEC_TIMEOUT_MILLIS, maxOutputBytes: Int = MAX_EXEC_OUTPUT): ExecResult =
        withContext(io) {
            val session = try {
                client.startSession()
            } catch (e: Throwable) {
                throw SshErrors.translate(e, endpoint.host)
            }
            session.use {
                val cmd = try {
                    it.exec(command)
                } catch (e: Throwable) {
                    throw SshErrors.translate(e, endpoint.host)
                }
                val stdout = BoundedSink(maxOutputBytes)
                val stderr = BoundedSink(maxOutputBytes)
                val deadline = System.currentTimeMillis() + timeoutMillis
                val errThread = Thread { cmd.errorStream.copyTo(stderr) }.apply { isDaemon = true; start() }
                cmd.inputStream.copyTo(stdout)
                errThread.join(maxOf(1L, deadline - System.currentTimeMillis()))
                cmd.join(maxOf(1L, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS)
                if (cmd.isOpen) {
                    runCatching { cmd.close() }
                    throw NexException(ErrorKind.TIMEOUT, "Command did not finish in time", endpoint.host)
                }
                ExecResult(cmd.exitStatus, stdout.text(), stderr.text(), stdout.truncated || stderr.truncated)
            }
        }

    /** Round-trip time of an SSH global request, or null if the server did not answer in time. */
    suspend fun measureLatency(timeoutMillis: Long = LATENCY_TIMEOUT_MILLIS): Long? = withContext(io) {
        if (!isConnected) return@withContext null
        val start = System.nanoTime()
        try {
            val promise = client.connection.sendGlobalRequest("keepalive@openssh.com", true, ByteArray(0))
            // Servers answer unknown requests with REQUEST_FAILURE; either answer is a valid round trip.
            runCatching { promise.retrieve(timeoutMillis, TimeUnit.MILLISECONDS) }
            if (!promise.isDelivered && !promise.inError()) null else (System.nanoTime() - start) / NANOS_PER_MILLI
        } catch (e: Exception) {
            null
        }
    }

    override fun close() {
        runCatching { client.disconnect() }
    }

    private class BoundedSink(private val limit: Int) : java.io.OutputStream() {
        private val buffer = ByteArrayOutputStream()
        var truncated = false
            private set

        override fun write(b: Int) {
            if (buffer.size() < limit) buffer.write(b) else truncated = true
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            val room = limit - buffer.size()
            if (room <= 0) {
                truncated = true
                return
            }
            buffer.write(b, off, minOf(room, len))
            if (len > room) truncated = true
        }

        fun text() = buffer.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val DEFAULT_EXEC_TIMEOUT_MILLIS = 60_000L
        const val MAX_EXEC_OUTPUT = 1 shl 20
        private const val LATENCY_TIMEOUT_MILLIS = 5_000L
        private const val NANOS_PER_MILLI = 1_000_000L
        private val PTY_MODES = mapOf(PTYMode.ECHO to 1)
    }
}

/** An interactive shell channel with a PTY. */
class SshShell internal constructor(
    private val session: Session,
    private val shell: Session.Shell,
    private val io: CoroutineDispatcher,
) : Closeable {
    private val writeLock = Mutex()

    val isOpen: Boolean get() = shell.isOpen

    /**
     * Reads output until the channel closes, delivering chunks to [onData]. Blocks the calling IO
     * coroutine; cancel the coroutine (or [close]) to stop.
     */
    suspend fun readLoop(onData: (ByteArray, Int) -> Unit) = withContext(io) {
        val buffer = ByteArray(READ_BUFFER)
        val input: InputStream = shell.inputStream
        try {
            while (currentCoroutineContext().isActive) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n > 0) onData(buffer, n)
            }
        } catch (e: java.io.IOException) {
            if (shell.isOpen) throw SshErrors.translate(e, "")
        }
    }

    suspend fun write(data: ByteArray) = writeLock.withLock {
        withContext(io) {
            try {
                shell.outputStream.write(data)
                shell.outputStream.flush()
            } catch (e: Throwable) {
                throw SshErrors.translate(e, "")
            }
        }
    }

    suspend fun resize(size: PtySize) = withContext(io) {
        runCatching { shell.changeWindowDimensions(size.columns, size.rows, size.widthPixels, size.heightPixels) }
    }

    override fun close() {
        runCatching { shell.close() }
        runCatching { session.close() }
    }

    private companion object { const val READ_BUFFER = 32 * 1024 }
}
