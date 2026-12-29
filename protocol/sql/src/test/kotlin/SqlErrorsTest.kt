import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.protocol.sql.SqlErrors
import java.net.ConnectException
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlErrorsTest {
    private val postgres = DatabaseConfig(DatabaseEngine.POSTGRESQL, host = "db.example.com", database = "missing")

    private fun kindOf(e: SQLException) = SqlErrors.classify(e, postgres).kind

    @Test
    fun serverErrorsMapToTheirKinds() {
        assertEquals(ErrorKind.DATABASE_NOT_FOUND, kindOf(SQLException("database \"missing\" does not exist", "3D000")))
        assertEquals(ErrorKind.DATABASE_NOT_FOUND, kindOf(SQLException("Unknown database 'missing'", "42000", 1049)))
        assertEquals(ErrorKind.AUTHENTICATION_FAILED, kindOf(SQLException("password authentication failed", "28P01")))
        assertEquals(ErrorKind.AUTHENTICATION_FAILED, kindOf(SQLException("Access denied", "28000", 1045)))
        assertEquals(ErrorKind.PERMISSION_DENIED, kindOf(SQLException("permission denied for table t", "42501")))
        assertEquals(ErrorKind.PROTOCOL_ERROR, kindOf(SQLException("syntax error", "42601")))
    }

    @Test
    fun networkCausesAreClassifiedLikeOtherConnections() {
        val refused = SQLException("Connection to db.example.com refused", "08001", ConnectException("Connection refused"))
        assertEquals(ErrorKind.CONNECTION_REFUSED, kindOf(refused))
    }
}
