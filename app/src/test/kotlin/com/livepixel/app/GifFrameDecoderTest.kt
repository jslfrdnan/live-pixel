package com.livepixel.app

import com.livepixel.app.pixelfx.GifFrameDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class GifFrameDecoderTest {

    /**
     * Writes an uncompressed LZW stream using explicit clear codes before every pixel
     * so tests don't depend on a separate LZW encoder implementation.
     */
    private fun encodeUncompressedLzw(indices: IntArray, minCodeSize: Int = 2): ByteArray {
        val clearCode = 1 shl minCodeSize
        val endCode = clearCode + 1
        val codeBits = minCodeSize + 1

        var bitBuf = 0
        var bitCount = 0
        val raw = ByteArrayOutputStream()

        fun writeCode(code: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeBits
            while (bitCount >= 8) {
                raw.write(bitBuf and 0xFF)
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        writeCode(clearCode)
        for (px in indices) {
            writeCode(px)
            writeCode(clearCode)
        }
        writeCode(endCode)
        if (bitCount > 0) raw.write(bitBuf and 0xFF)

        val lzwBytes = raw.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(minCodeSize)
        var off = 0
        while (off < lzwBytes.size) {
            val chunk = minOf(255, lzwBytes.size - off)
            out.write(chunk)
            out.write(lzwBytes, off, chunk)
            off += chunk
        }
        out.write(0) // block terminator
        return out.toByteArray()
    }

    private fun buildTestGif(
        width: Int,
        height: Int,
        frames: List<Triple<IntArray, Int, Int>>, // (indices, delayCs, disposal)
        transparentIndex: Int = 0,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
        }

        // Header
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        // Logical Screen Descriptor: 4-color GCT (packed: 0x80 | 0x01)
        u16(width)
        u16(height)
        out.write(0x81)
        out.write(0)
        out.write(0)

        // GCT (4 colors): 0=unused/transparent, 1=red, 2=green, 3=blue
        val palette = byteArrayOf(
            0, 0, 0,
            255.toByte(), 0, 0,
            0, 255.toByte(), 0,
            0, 0, 255.toByte(),
        )
        out.write(palette)

        for ((pixels, delayCs, disposal) in frames) {
            // Graphic Control Extension
            out.write(0x21)
            out.write(0xF9)
            out.write(4)
            val packed = ((disposal and 0x07) shl 2) or 0x01 // transparent flag on
            out.write(packed)
            u16(delayCs)
            out.write(transparentIndex)
            out.write(0)

            // Image Descriptor (full canvas)
            out.write(0x2C)
            u16(0)
            u16(0)
            u16(width)
            u16(height)
            out.write(0) // no LCT, not interlaced

            // Image Data
            out.write(encodeUncompressedLzw(pixels, minCodeSize = 2))
        }

        // Trailer
        out.write(0x3B)
        return out.toByteArray()
    }

    @Test
    fun detectsGifHeaderProperly() {
        assertTrue(GifFrameDecoder.isGifHeader("GIF89a...".toByteArray(Charsets.US_ASCII)))
        assertTrue(GifFrameDecoder.isGifHeader("GIF87a...".toByteArray(Charsets.US_ASCII)))
        assertFalse(GifFrameDecoder.isGifHeader(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
        assertFalse(GifFrameDecoder.isGifHeader(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun decodesMultiFrameGifWithTransparencyAndDisposalTwo() {
        // 2x2 GIF:
        // Frame 0 (100ms, disposal=2 restore transparent): top-left red, rest transparent
        // Frame 1 (200ms, disposal=1 keep): bottom-right green, rest transparent
        // Because Frame 0 used disposal=2, Frame 1's top-left must be cleared to transparent!
        val gif = buildTestGif(
            width = 2,
            height = 2,
            frames = listOf(
                Triple(intArrayOf(1, 0, 0, 0), 10, 2),
                Triple(intArrayOf(0, 0, 0, 2), 20, 1),
            ),
            transparentIndex = 0,
        )

        val decoded = GifFrameDecoder.decode(gif)
        assertNotNull(decoded)
        decoded!!
        assertEquals(2, decoded.width)
        assertEquals(2, decoded.height)
        assertEquals(2, decoded.frames.size)

        // Frame 0 assertions
        assertEquals(100, decoded.frames[0].durationMs)
        assertEquals(0xFFFF0000.toInt(), decoded.frames[0].pixels[0])
        assertEquals(0x00000000, decoded.frames[0].pixels[1])
        assertEquals(0x00000000, decoded.frames[0].pixels[2])
        assertEquals(0x00000000, decoded.frames[0].pixels[3])

        // Frame 1 assertions
        assertEquals(200, decoded.frames[1].durationMs)
        assertEquals(0x00000000, decoded.frames[1].pixels[0])
        assertEquals(0x00000000, decoded.frames[1].pixels[1])
        assertEquals(0x00000000, decoded.frames[1].pixels[2])
        assertEquals(0xFF00FF00.toInt(), decoded.frames[1].pixels[3])
    }

    @Test
    fun subsamplingPreservesTotalAnimationDuration() {
        val frames = (0 until 10).map { Triple(intArrayOf(1, 0, 0, 0), 10, 2) } // 10 * 100ms = 1000ms
        val gif = buildTestGif(width = 2, height = 2, frames = frames)
        val decoded = GifFrameDecoder.decode(gif, maxFrames = 5)
        assertNotNull(decoded)
        decoded!!
        assertEquals(5, decoded.frames.size)
        assertEquals(1000, decoded.frames.sumOf { it.durationMs })
    }

    @Test
    fun computeAtlasGridRespectsMaxTextureSizeAndSubsamplesWhenNeeded() {
        val normal = GifFrameDecoder.computeAtlasGrid(64, 80, 45, maxAtlasDim = 4096)
        assertNotNull(normal)
        normal!!
        assertEquals(1, normal.stride)
        assertTrue(normal.atlasWidth <= 4096)
        assertTrue(normal.atlasHeight <= 4096)
        assertTrue(normal.cols * normal.rows >= 45)

        val huge = GifFrameDecoder.computeAtlasGrid(512, 512, 100, maxAtlasDim = 2048)
        assertNotNull(huge)
        huge!!
        assertTrue(huge.stride > 1)
        assertTrue(huge.atlasWidth <= 2048)
        assertTrue(huge.atlasHeight <= 2048)

        assertNull(GifFrameDecoder.computeAtlasGrid(5000, 64, 1, maxAtlasDim = 4096))
    }
}
