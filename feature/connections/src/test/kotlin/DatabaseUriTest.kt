import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.SslMode
import com.nexcontrol.feature.connections.editor.CredentialChoice
import com.nexcontrol.feature.connections.editor.EditorForm
import com.nexcontrol.feature.connections.editor.parseDatabaseUri
import com.nexcontrol.feature.connections.editor.withHostInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DatabaseUriTest {
    @Test
    fun parsesPostgresUrlsLikeHostingProvidersShowThem() {
        val uri = parseDatabaseUri("postgresql://app_user:p%40ss@ep-sample-pooler.region.example.com/mydb?sslmode=require")!!
        assertEquals(DatabaseEngine.POSTGRESQL, uri.engine)
        assertEquals("ep-sample-pooler.region.example.com", uri.host)
        assertNull(uri.port)
        assertEquals("mydb", uri.database)
        assertEquals("app_user", uri.username)
        assertEquals("p@ss", uri.password)
        assertEquals(SslMode.REQUIRE, uri.sslMode)
    }

    @Test
    fun parsesPortsIpv6AndOtherEngines() {
        val mysql = parseDatabaseUri("mysql://root@[::1]:3307/shop?ssl-mode=VERIFY_IDENTITY")!!
        assertEquals(DatabaseEngine.MYSQL, mysql.engine)
        assertEquals("::1", mysql.host)
        assertEquals(3307, mysql.port)
        assertNull(mysql.password)
        assertEquals(SslMode.VERIFY_FULL, mysql.sslMode)
        assertEquals(DatabaseEngine.MARIADB, parseDatabaseUri("mariadb://u:p@db/x")!!.engine)
        assertNull(parseDatabaseUri("db.example.com:5432"))
        assertNull(parseDatabaseUri("https://example.com"))
    }

    @Test
    fun pastingAUrlIntoTheHostFieldFillsTheForm() {
        val form = EditorForm.new(ConnectionKind.DATABASE)
            .withHostInput("postgres://app_user:secret@db.example.com:6543/mydb?sslmode=disable", split = true)
        val config = form.config as DatabaseConfig
        assertEquals(DatabaseEngine.POSTGRESQL, config.engine)
        assertEquals("db.example.com", config.host)
        assertEquals("6543", form.portText)
        assertEquals("mydb", config.database)
        assertEquals("app_user", config.username)
        assertEquals(SslMode.DISABLE, config.sslMode)
        assertEquals("secret", (form.credential as CredentialChoice.NewPassword).password)
        assertEquals("db.example.com", form.name)
    }
}
