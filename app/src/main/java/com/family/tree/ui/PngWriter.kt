package com.family.tree.ui

import java.io.Closeable
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/** Minimal streaming PNG (8-bit RGB): rows are compressed as they arrive. */
class PngWriter(out: OutputStream, private val width: Int, height: Int) : Closeable {
    private val data = DataOutputStream(out)
    private val deflater = Deflater(6)
    private val packed = ByteArray(64 * 1024)
    private val raw = ByteArray(1 + width * 3)

    init {
        data.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
        val header = ByteArray(13)
        for (i in 0..3) {
            header[i] = (width ushr (24 - 8 * i)).toByte()
            header[4 + i] = (height ushr (24 - 8 * i)).toByte()
        }
        header[8] = 8 // bits per channel
        header[9] = 2 // RGB
        chunk("IHDR", header, header.size)
    }

    /** One row of ARGB pixels, top to bottom. */
    fun row(pixels: IntArray) {
        raw[0] = 1 // "Sub" filter: store the difference from the pixel on the left
        var r = 0
        var g = 0
        var b = 0
        for (x in 0 until width) {
            val p = pixels[x]
            val nr = p shr 16 and 255
            val ng = p shr 8 and 255
            val nb = p and 255
            raw[1 + x * 3] = (nr - r).toByte()
            raw[2 + x * 3] = (ng - g).toByte()
            raw[3 + x * 3] = (nb - b).toByte()
            r = nr; g = ng; b = nb
        }
        deflater.setInput(raw)
        while (!deflater.needsInput()) drain()
    }

    private fun drain() {
        val n = deflater.deflate(packed)
        if (n > 0) chunk("IDAT", packed, n)
    }

    private fun chunk(type: String, bytes: ByteArray, length: Int) {
        val name = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32()
        crc.update(name)
        crc.update(bytes, 0, length)
        data.writeInt(length)
        data.write(name)
        data.write(bytes, 0, length)
        data.writeInt(crc.value.toInt())
    }

    override fun close() {
        deflater.finish()
        while (!deflater.finished()) drain()
        deflater.end()
        chunk("IEND", ByteArray(0), 0)
        data.flush()
    }
}
