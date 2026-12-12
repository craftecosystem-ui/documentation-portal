package com.offlinetracer.export

import com.offlinetracer.imaging.GrayF
import com.offlinetracer.imaging.Px
import com.offlinetracer.imaging.RgbaImage
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Inflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

class PngEncoderTest {

    @Test
    fun everyChunkCrcValidates() {
        val chunks = parse(PngEncoder.encode(Fixtures.image(16, 11)))
        assertEquals("IHDR", chunks.first().type, "IHDR must be the first chunk")
        assertEquals("IEND", chunks.last().type, "IEND must be the last chunk")
        assertTrue(chunks.any { it.type == "IDAT" }, "there must be image data")
        assertEquals(0, chunks.last().data.size, "IEND carries no data")
    }

    @Test
    fun ihdrDescribesAnEightBitRgbaImage() {
        val ihdr = parse(PngEncoder.encode(Fixtures.image(13, 5))).first { it.type == "IHDR" }.data
        assertEquals(13, be32(ihdr, 0), "width is big-endian")
        assertEquals(5, be32(ihdr, 4), "height is big-endian")
        assertEquals(8, ihdr[8].toInt(), "bit depth")
        assertEquals(6, ihdr[9].toInt(), "colour type 6 = truecolour with alpha")
        assertEquals(0, ihdr[10].toInt(), "compression method")
        assertEquals(0, ihdr[11].toInt(), "filter method")
        assertEquals(0, ihdr[12].toInt(), "interlace")
    }

    @Test
    fun rgbaPixelsRoundTripExactly() {
        val src = Fixtures.image(23, 17)
        val raw = decode(PngEncoder.encode(src), 4)
        assertEquals(23 * 4, raw.stride)
        for (y in 0 until 17) {
            for (x in 0 until 23) {
                val o = y * raw.stride + x * 4
                val argb = src[x, y]
                assertEquals((argb ushr 16) and 0xFF, raw.bytes[o].toInt() and 0xFF, "R at $x,$y")
                assertEquals((argb ushr 8) and 0xFF, raw.bytes[o + 1].toInt() and 0xFF, "G at $x,$y")
                assertEquals(argb and 0xFF, raw.bytes[o + 2].toInt() and 0xFF, "B at $x,$y")
                assertEquals((argb ushr 24) and 0xFF, raw.bytes[o + 3].toInt() and 0xFF, "A at $x,$y")
            }
        }
    }

    @Test
    fun physIsWrittenOnlyWhenAResolutionIsGiven() {
        assertTrue(parse(PngEncoder.encode(Fixtures.image(4, 4))).none { it.type == "pHYs" })
        val withDpi = parse(PngEncoder.encode(Fixtures.image(4, 4), 300))
        val phys = withDpi.firstOrNull { it.type == "pHYs" }
        assertNotNull(phys, "pHYs expected when dpi > 0")
        assertEquals(11811, be32(phys.data, 0), "300 dpi is 11811 pixels per metre")
        assertEquals(1, phys.data[8].toInt(), "unit specifier: metre")
    }

    private class Chunk(val type: String, val data: ByteArray)

    private class Raw(val bytes: ByteArray, val stride: Int)

    private fun parse(png: ByteArray): List<Chunk> {
        assertTrue(png.size > 8, "file is too short to be a PNG")
        var p = 8
        val chunks = ArrayList<Chunk>()
        while (p + 8 <= png.size) {
            val len = be32(png, p)
            assertTrue(len >= 0 && p + 12 + len <= png.size, "chunk length $len overruns the file")
            val type = String(png, p + 4, 4, Charsets.US_ASCII)
            val data = png.copyOfRange(p + 8, p + 8 + len)
            val stored = be32(png, p + 8 + len)
            val crc = CRC32()
            crc.update(png, p + 4, 4 + len)
            assertEquals(crc.value.toInt(), stored, "CRC mismatch on chunk $type")
            chunks.add(Chunk(type, data))
            p += 12 + len
        }
        assertEquals(png.size, p, "trailing bytes after the last chunk")
        return chunks
    }

    private fun decode(png: ByteArray, bpp: Int): Raw {
        val chunks = parse(png)
        val ihdr = chunks.first { it.type == "IHDR" }.data
        val w = be32(ihdr, 0)
        val h = be32(ihdr, 4)
        val compressed = ByteArrayOutputStream()
        for (c in chunks) if (c.type == "IDAT") compressed.write(c.data)
        val filtered = inflate(compressed.toByteArray())
        val stride = w * bpp
        assertEquals((stride + 1) * h, filtered.size, "unexpected raw scanline length")

        val out = ByteArray(stride * h)
        val prev = ByteArray(stride)
        var sp = 0
        for (y in 0 until h) {
            val type = filtered[sp].toInt() and 0xFF
            sp++
            val row = y * stride
            for (i in 0 until stride) {
                val x = filtered[sp + i].toInt() and 0xFF
                val a = if (i >= bpp) out[row + i - bpp].toInt() and 0xFF else 0
                val b = prev[i].toInt() and 0xFF
                val c = if (i >= bpp) prev[i - bpp].toInt() and 0xFF else 0
                val v = when (type) {
                    0 -> x
                    1 -> x + a
                    2 -> x + b
                    3 -> x + ((a + b) shr 1)
                    4 -> x + paeth(a, b, c)
                    else -> fail("illegal filter type $type on row $y")
                }
                out[row + i] = (v and 0xFF).toByte()
            }
            sp += stride
            System.arraycopy(out, row, prev, 0, stride)
        }
        return Raw(out, stride)
    }

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }

    private fun inflate(data: ByteArray): ByteArray {
        val inf = Inflater()
        inf.setInput(data)
        val out = ByteArrayOutputStream(data.size * 4 + 64)
        val buf = ByteArray(1 shl 16)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(buf, 0, n)
        }
        inf.end()
        return out.toByteArray()
    }

    private fun be32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)
}
