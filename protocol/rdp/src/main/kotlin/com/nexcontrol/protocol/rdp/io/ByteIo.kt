package com.nexcontrol.protocol.rdp.io

import com.nexcontrol.core.common.ErrorKind
import com.nexcontrol.core.common.NexException
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/** Thrown (as a protocol error) when a PDU is shorter than its declared structure. */
internal fun malformed(what: String): Nothing = throw NexException(ErrorKind.PROTOCOL_ERROR, "Malformed $what")

/** Bounds-checked reader over a byte array; RDP mixes little-endian (most) and big-endian (TPKT, PER). */
class ByteReader(private val data: ByteArray, private var pos: Int = 0, private val limit: Int = data.size) {
    val position: Int get() = pos
    val remaining: Int get() = limit - pos

    fun require(n: Int) {
        if (n < 0 || pos + n > limit) malformed("PDU (needs $n bytes, has $remaining)")
    }

    fun u8(): Int {
        require(1)
        return data[pos++].toInt() and 0xFF
    }

    fun u16le(): Int {
        require(2)
        val v = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
        pos += 2
        return v
    }

    fun u16be(): Int {
        require(2)
        val v = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
        pos += 2
        return v
    }

    fun u32le(): Long {
        require(4)
        var v = 0L
        for (i in 0 until 4) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
        pos += 4
        return v
    }

    fun i32le(): Int = u32le().toInt()

    fun u32be(): Long {
        require(4)
        var v = 0L
        for (i in 0 until 4) v = (v shl 8) or (data[pos + i].toLong() and 0xFF)
        pos += 4
        return v
    }

    fun u64le(): Long {
        require(8)
        var v = 0L
        for (i in 0 until 8) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
        pos += 8
        return v
    }

    fun bytes(n: Int): ByteArray {
        require(n)
        return data.copyOfRange(pos, pos + n).also { pos += n }
    }

    fun skip(n: Int) {
        require(n)
        pos += n
    }

    /** A reader over the next [n] bytes; this reader advances past them. */
    fun sub(n: Int): ByteReader {
        require(n)
        return ByteReader(data, pos, pos + n).also { pos += n }
    }

    fun peekU8(): Int {
        require(1)
        return data[pos].toInt() and 0xFF
    }

    fun utf16(n: Int): String = String(bytes(n), StandardCharsets.UTF_16LE).trimEnd('\u0000')
}

class ByteWriter(initial: Int = 64) {
    private val out = ByteArrayOutputStream(initial)
    val size: Int get() = out.size()

    fun u8(v: Int) = apply { out.write(v and 0xFF) }

    fun u16le(v: Int) = apply {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    fun u16be(v: Int) = apply {
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    fun u32le(v: Long) = apply { for (i in 0 until 4) out.write(((v ushr (8 * i)) and 0xFF).toInt()) }
    fun u32le(v: Int) = u32le(v.toLong() and 0xFFFFFFFFL)

    fun u32be(v: Long) = apply { for (i in 3 downTo 0) out.write(((v ushr (8 * i)) and 0xFF).toInt()) }

    fun u64le(v: Long) = apply { for (i in 0 until 8) out.write(((v ushr (8 * i)) and 0xFF).toInt()) }

    fun bytes(b: ByteArray) = apply { out.write(b) }

    fun zeros(n: Int) = apply { repeat(n) { out.write(0) } }

    /** UTF-16LE, optionally NUL-terminated, optionally padded to a fixed byte length. */
    fun utf16(s: String, terminate: Boolean = false, fixedBytes: Int? = null) = apply {
        val encoded = (if (terminate) s + "\u0000" else s).toByteArray(StandardCharsets.UTF_16LE)
        if (fixedBytes == null) {
            out.write(encoded)
        } else {
            out.write(encoded, 0, minOf(encoded.size, fixedBytes))
            repeat(fixedBytes - minOf(encoded.size, fixedBytes)) { out.write(0) }
        }
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

fun utf16le(s: String): ByteArray = s.toByteArray(StandardCharsets.UTF_16LE)
