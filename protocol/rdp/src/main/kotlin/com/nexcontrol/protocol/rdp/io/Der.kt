package com.nexcontrol.protocol.rdp.io

import java.io.ByteArrayOutputStream

/**
 * Minimal ASN.1 DER for CredSSP (TSRequest, TSCredentials) and for pulling the subject public key out
 * of the server certificate. Only the constructs those structures use are supported.
 */
object Der {
    const val INTEGER = 0x02
    const val BIT_STRING = 0x03
    const val OCTET_STRING = 0x04
    const val SEQUENCE = 0x30

    fun contextTag(n: Int) = 0xA0 or n

    fun tlv(tag: Int, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        writeLength(out, value.size)
        out.write(value)
        return out.toByteArray()
    }

    fun sequence(vararg items: ByteArray): ByteArray = tlv(SEQUENCE, items.fold(ByteArray(0)) { acc, b -> acc + b })
    fun octetString(value: ByteArray) = tlv(OCTET_STRING, value)
    fun explicit(n: Int, value: ByteArray) = tlv(contextTag(n), value)

    fun integer(value: Long): ByteArray {
        var bytes = java.math.BigInteger.valueOf(value).toByteArray()
        if (bytes.isEmpty()) bytes = byteArrayOf(0)
        return tlv(INTEGER, bytes)
    }

    private fun writeLength(out: ByteArrayOutputStream, length: Int) {
        when {
            length < 0x80 -> out.write(length)
            length <= 0xFF -> {
                out.write(0x81)
                out.write(length)
            }
            length <= 0xFFFF -> {
                out.write(0x82)
                out.write(length ushr 8)
                out.write(length and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write(length ushr 16)
                out.write((length ushr 8) and 0xFF)
                out.write(length and 0xFF)
            }
        }
    }

    /** A decoded element: tag and raw value bytes. */
    class Element(val tag: Int, val value: ByteArray) {
        fun children(): List<Element> = parseAll(value)
        fun asLong(): Long = java.math.BigInteger(value).toLong()
    }

    fun parse(data: ByteArray): Element = parseAll(data).firstOrNull() ?: malformed("DER")

    fun parseAll(data: ByteArray): List<Element> {
        val result = ArrayList<Element>()
        var pos = 0
        while (pos < data.size) {
            val tag = data[pos++].toInt() and 0xFF
            if (pos >= data.size) malformed("DER length")
            var length = data[pos++].toInt() and 0xFF
            if (length and 0x80 != 0) {
                val count = length and 0x7F
                if (count == 0 || count > 3 || pos + count > data.size) malformed("DER length")
                length = 0
                repeat(count) { length = (length shl 8) or (data[pos++].toInt() and 0xFF) }
            }
            if (pos + length > data.size) malformed("DER value")
            result += Element(tag, data.copyOfRange(pos, pos + length))
            pos += length
        }
        return result
    }

    /**
     * Returns the contents of the subjectPublicKey BIT STRING inside a SubjectPublicKeyInfo — the value
     * CredSSP binds to (for RSA: the DER RSAPublicKey).
     */
    fun subjectPublicKey(subjectPublicKeyInfo: ByteArray): ByteArray {
        val spki = parse(subjectPublicKeyInfo).children()
        val bitString = spki.getOrNull(1)?.takeIf { it.tag == BIT_STRING } ?: malformed("SubjectPublicKeyInfo")
        return bitString.value.copyOfRange(1, bitString.value.size)
    }
}
