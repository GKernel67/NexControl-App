package com.nexcontrol.core.security

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets

/**
 * Holder for secret material (passwords, private keys, tokens). It deliberately has no useful
 * [toString] and no [equals], so a secret cannot leak through logging, string templates or data class
 * printing. Call [wipe] when done; the backing array is zeroed.
 *
 * Note: protocol libraries ultimately need `String`/`char[]` copies; those are kept as short-lived as
 * the library allows. JVM strings cannot be wiped, which is a documented limitation.
 */
class Secret private constructor(private var chars: CharArray?) {

    val isEmpty: Boolean get() = chars?.isEmpty() ?: true

    /** Explicit, grep-able access to the plaintext. */
    fun reveal(): String = String(requireChars())

    fun <T> useChars(block: (CharArray) -> T): T = block(requireChars())

    fun toUtf8Bytes(): ByteArray {
        val encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(requireChars()))
        val bytes = ByteArray(encoded.remaining())
        encoded.get(bytes)
        wipeBuffer(encoded)
        return bytes
    }

    fun copy(): Secret = Secret(requireChars().copyOf())

    fun wipe() {
        chars?.fill('\u0000')
        chars = null
    }

    private fun requireChars(): CharArray = checkNotNull(chars) { "Secret has been wiped" }

    override fun toString(): String = "Secret(••••)"

    companion object {
        fun of(value: String): Secret = Secret(value.toCharArray())
        fun of(value: CharArray): Secret = Secret(value.copyOf())

        fun fromUtf8(bytes: ByteArray): Secret {
            val decoded = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(bytes))
            val chars = CharArray(decoded.remaining())
            decoded.get(chars)
            decoded.array().fill('\u0000')
            return Secret(chars)
        }

        private fun wipeBuffer(buffer: ByteBuffer) {
            if (buffer.hasArray()) buffer.array().fill(0)
        }
    }
}
