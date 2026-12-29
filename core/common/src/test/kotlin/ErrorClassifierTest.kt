import com.nexcontrol.core.common.ErrorClassifier
import com.nexcontrol.core.common.ErrorKind
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertEquals

class ErrorClassifierTest {
    @Test
    fun `maps common network failures`() {
        assertEquals(ErrorKind.DNS_FAILURE, ErrorClassifier.classify(UnknownHostException("nope")).kind)
        assertEquals(ErrorKind.TIMEOUT, ErrorClassifier.classify(SocketTimeoutException()).kind)
        assertEquals(ErrorKind.CONNECTION_REFUSED, ErrorClassifier.classify(ConnectException("Connection refused")).kind)
        assertEquals(
            ErrorKind.NETWORK_UNAVAILABLE,
            ErrorClassifier.classify(ConnectException("connect failed: ENETUNREACH (Network is unreachable)")).kind,
        )
    }

    @Test
    fun `walks the cause chain`() {
        val wrapped = IOException("outer", RuntimeException("mid", UnknownHostException("db.example")))
        val error = ErrorClassifier.classify(wrapped, host = "db.example")
        assertEquals(ErrorKind.DNS_FAILURE, error.kind)
        assertEquals("db.example", error.host)
    }

    @Test
    fun `certificate problems are distinguished from generic tls failures`() {
        val untrusted = SSLHandshakeException("PKIX path building failed").apply { initCause(CertificateException("x")) }
        assertEquals(ErrorKind.CERTIFICATE_UNTRUSTED, ErrorClassifier.classify(untrusted).kind)
        assertEquals(ErrorKind.TLS_FAILURE, ErrorClassifier.classify(SSLHandshakeException("protocol_version")).kind)
    }
}
