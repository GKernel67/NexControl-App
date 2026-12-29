import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.SslMode
import com.nexcontrol.protocol.sql.SqlClient
import org.junit.After
import org.junit.Before
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A server without tzdata-legacy: refuses "Asia/Calcutta" as Debian 13's PostgreSQL does, then the password. */
class PostgresTimeZoneTest {
    private val original = TimeZone.getDefault()
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val zones = Collections.synchronizedList(mutableListOf<String>())

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Calcutta"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching { server.accept() }.getOrNull()?.use { socket ->
                val input = DataInputStream(socket.getInputStream())
                val startup = ByteArray(input.readInt() - 4).also(input::readFully)
                val parameters = String(startup, 4, startup.size - 4).split('\u0000').chunked(2).filter { it.size == 2 }.associate { it[0] to it[1] }
                val zone = parameters.getValue("TimeZone").also(zones::add)
                val (state, message) = if (zone == "Asia/Calcutta") {
                    "22023" to "invalid value for parameter \"TimeZone\": \"$zone\""
                } else {
                    "28P01" to "password authentication failed"
                }
                val body = "SFATAL\u0000C$state\u0000M$message\u0000\u0000".toByteArray()
                socket.getOutputStream().apply {
                    write('E'.code)
                    write(java.nio.ByteBuffer.allocate(4).putInt(body.size + 4).array())
                    write(body)
                    flush()
                }
            }
        }
    }

    @After
    fun tearDown() {
        server.close()
        TimeZone.setDefault(original)
    }

    @Test
    fun `an old time zone name the server refuses is sent again as an offset`() {
        val config = DatabaseConfig(
            engine = DatabaseEngine.POSTGRESQL, host = "127.0.0.1", port = server.localPort,
            database = "shop", username = "nex", sslMode = SslMode.DISABLE,
        )
        val error = assertFailsWith<NexException> { SqlClient.test(config, "secret") }
        // POSIX sign: GMT-05:30 is 5 h 30 min east of Greenwich.
        assertEquals(listOf("Asia/Calcutta", "GMT-05:30"), zones)
        assertEquals(ErrorKind.AUTHENTICATION_FAILED, error.kind, "the second login's own error is reported")
        assertEquals("Asia/Calcutta", TimeZone.getDefault().id, "the app's time zone is restored")
    }
}
