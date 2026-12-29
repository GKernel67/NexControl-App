package com.nexcontrol.protocol.sql

import com.nexcontrol.core.model.DatabaseConfig
import com.nexcontrol.core.model.DatabaseEngine
import com.nexcontrol.core.model.SslMode
import com.nexcontrol.core.common.HostAddress
import java.net.URLEncoder
import java.sql.Connection
import java.sql.SQLException
import java.util.Locale
import java.util.Properties
import java.util.TimeZone
import kotlin.math.abs

/** Small JDBC boundary for the network SQL engines shipped by NexControl. Calls must run off the UI thread. */
object SqlClient {
    data class Result(
        val columns: List<String>,
        val rows: List<List<String>>,
        val affectedRows: Int,
        val elapsedMillis: Long,
    )

    /** What a successful [test] learned about the server. */
    data class TestResult(val latencyMillis: Long, val serverVersion: String)

    fun execute(config: DatabaseConfig, password: String?, sql: String): Result {
        require(config.engine in NETWORK_ENGINES) { "${config.engine.displayName} is not available in the SQL workspace" }
        val started = System.nanoTime()
        return connect(config, password).use { connection ->
            if (config.readOnly) connection.isReadOnly = true
            connection.createStatement().use { statement ->
                statement.queryTimeout = config.queryTimeoutSeconds
                val hasRows = statement.execute(sql)
                val resultSet = if (hasRows) statement.resultSet else null
                if (resultSet != null) resultSet.use { result ->
                    val metadata = result.metaData
                    val columns = (1..metadata.columnCount).map { metadata.getColumnLabel(it) }
                    val rows = buildList {
                        while (size < MAX_ROWS && result.next()) {
                            add((1..metadata.columnCount).map { index -> result.getString(index) ?: "NULL" })
                        }
                    }
                    Result(columns, rows, rows.size, elapsed(started))
                } else {
                    Result(emptyList(), emptyList(), statement.updateCount.coerceAtLeast(0), elapsed(started))
                }
            }
        }
    }

    /**
     * Logs in and runs `SELECT 1`: proves address, TLS, credentials and database name, not just an open port.
     * Throws [com.nexcontrol.core.common.NexException] classified by [SqlErrors].
     */
    fun test(config: DatabaseConfig, password: String?): TestResult {
        require(config.engine in NETWORK_ENGINES) { "${config.engine.displayName} cannot be tested over the network" }
        val started = System.nanoTime()
        return SqlErrors.classifying(config) {
            connect(config, password).use { connection ->
                connection.createStatement().use { it.execute("SELECT 1") }
                TestResult(elapsed(started), "${connection.metaData.databaseProductName} ${connection.metaData.databaseProductVersion}")
            }
        }
    }

    /**
     * Database names on the server, when the account may list them (shown when the configured one does not
     * exist). PostgreSQL connects to its `postgres` maintenance database; MySQL / MariaDB use SHOW DATABASES.
     */
    fun listDatabases(config: DatabaseConfig, password: String?): List<String> {
        val (maintenance, query) = when (config.engine) {
            DatabaseEngine.POSTGRESQL -> "postgres" to "SELECT datname FROM pg_database WHERE NOT datistemplate AND datallowconn ORDER BY 1"
            DatabaseEngine.MYSQL, DatabaseEngine.MARIADB -> "" to "SHOW DATABASES"
            else -> return emptyList()
        }
        return connect(config.copy(database = maintenance), password).use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(query).use { rows -> buildList { while (rows.next()) add(rows.getString(1)) } }
            }
        }
    }

    private fun connect(config: DatabaseConfig, password: String?): Connection {
        val properties = Properties().apply {
            setProperty("user", config.username)
            password?.let { setProperty("password", it) }
            setProperty("connectTimeout", config.connectTimeoutSeconds.toString())
            setProperty("socketTimeout", config.queryTimeoutSeconds.toString())
        }
        // The database name is a path segment: encode it, so names with spaces or '?' cannot break the URL.
        val database = URLEncoder.encode(config.database, "UTF-8").replace("+", "%20")
        val host = HostAddress.format(config.host)
        val url = when (config.engine) {
            DatabaseEngine.POSTGRESQL -> "jdbc:postgresql://$host:${config.port}/$database?sslmode=${config.sslMode.jdbcValue}"
            DatabaseEngine.MYSQL, DatabaseEngine.MARIADB -> "jdbc:mariadb://$host:${config.port}/$database" +
                "?connectTimeout=${config.connectTimeoutSeconds * 1000}&socketTimeout=${config.queryTimeoutSeconds * 1000}" +
                "&useSsl=${config.sslMode != SslMode.DISABLE}"
            else -> error("Unsupported SQL engine")
        }
        // The drivers are called directly: DriverManager finds them through META-INF/services, which R8 drops.
        val driver = if (config.engine == DatabaseEngine.POSTGRESQL) org.postgresql.Driver() else org.mariadb.jdbc.Driver()
        val open = { driver.connect(url, properties) ?: throw SQLException("Driver rejected the URL", "08001") }
        return try {
            open()
        } catch (e: SQLException) {
            if (config.engine != DatabaseEngine.POSTGRESQL || !SqlErrors.isTimeZoneRejected(e)) throw e
            withOffsetTimeZone(open)
        }
    }

    /**
     * pgjdbc logs in with the JVM's time zone name, and Android still uses old names for some zones
     * ("Asia/Calcutta"), which PostgreSQL on Debian 13 / Ubuntu 24.04 refuses: they moved to tzdata-legacy. Runs
     * [open] with the same zone as a plain UTC offset, which every server accepts.
     */
    @Synchronized
    private fun <T> withOffsetTimeZone(open: () -> T): T {
        val zone = TimeZone.getDefault()
        val minutes = zone.getOffset(System.currentTimeMillis()) / 60_000
        val id = "GMT%s%02d:%02d".format(Locale.ROOT, if (minutes < 0) "-" else "+", abs(minutes) / 60, abs(minutes) % 60)
        TimeZone.setDefault(TimeZone.getTimeZone(id))
        try {
            return open()
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    private val SslMode.jdbcValue: String get() = when (this) {
        SslMode.DISABLE -> "disable"
        SslMode.REQUIRE -> "require"
        SslMode.VERIFY_CA -> "verify-ca"
        SslMode.VERIFY_FULL -> "verify-full"
    }

    private fun elapsed(started: Long) = (System.nanoTime() - started) / 1_000_000
    private const val MAX_ROWS = 500
    private val NETWORK_ENGINES = setOf(DatabaseEngine.POSTGRESQL, DatabaseEngine.MYSQL, DatabaseEngine.MARIADB)
}
