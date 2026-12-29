package com.nexcontrol.protocol.sql

import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import com.nexcontrol.core.model.DatabaseConfig
import java.sql.SQLException

/**
 * Turns JDBC failures into the error kinds the UI explains, using SQLSTATE codes (and MySQL error numbers)
 * rather than driver messages. Network causes inside a driver exception keep their own kind (timeout, DNS, …).
 */
object SqlErrors {
    inline fun <T> classifying(config: DatabaseConfig, block: () -> T): T = try {
        block()
    } catch (e: SQLException) {
        throw classify(e, config)
    }

    fun classify(e: SQLException, config: DatabaseConfig): NexException {
        val detail = e.message.orEmpty().take(MAX_DETAIL)
        val kind = when {
            e.sqlState == SQLSTATE_INVALID_CATALOG || e.errorCode == MYSQL_UNKNOWN_DATABASE -> ErrorKind.DATABASE_NOT_FOUND
            e.sqlState in AUTH_STATES || e.errorCode == MYSQL_ACCESS_DENIED -> ErrorKind.AUTHENTICATION_FAILED
            e.sqlState == SQLSTATE_INSUFFICIENT_PRIVILEGE -> ErrorKind.PERMISSION_DENIED
            // Connection-class failures: the interesting cause is the socket / TLS exception underneath.
            e.sqlState?.startsWith(CONNECTION_CLASS) == true || e.cause != null ->
                ErrorClassifier.classify(e.cause ?: e, config.host).kind.takeUnless { it == ErrorKind.UNKNOWN } ?: ErrorKind.PROTOCOL_ERROR
            else -> ErrorKind.PROTOCOL_ERROR
        }
        return NexException(kind, detail, config.host, e)
    }

    /** The server does not know the time zone name sent at login (parameter names are not translated). */
    internal fun isTimeZoneRejected(e: SQLException): Boolean =
        e.sqlState == SQLSTATE_INVALID_PARAMETER_VALUE && e.message.orEmpty().contains("TimeZone")

    private const val SQLSTATE_INVALID_PARAMETER_VALUE = "22023"
    private const val SQLSTATE_INVALID_CATALOG = "3D000"
    private const val SQLSTATE_INSUFFICIENT_PRIVILEGE = "42501"
    private val AUTH_STATES = setOf("28000", "28P01")
    private const val CONNECTION_CLASS = "08"
    private const val MYSQL_UNKNOWN_DATABASE = 1049
    private const val MYSQL_ACCESS_DENIED = 1045
    private const val MAX_DETAIL = 300
}
