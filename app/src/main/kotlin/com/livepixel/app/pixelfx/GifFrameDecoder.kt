package com.livepixel.app.pixelfx

import kotlin.math.ceil
import kotlin.math.sqrt

data class DecodedGifFrame(
    val pixels: IntArray,
    val durationMs: Int,
)

data class DecodedGif(
    val width: Int,
    val height: Int,
    val frames: List<DecodedGifFrame>,
)

data class AtlasGrid(
    val cols: Int,
    val rows: Int,
    val atlasWidth: Int,
    val atlasHeight: Int,
    val stride: Int,
)

/**
 * Pure-Kotlin GIF87a / GIF89a decoder with zero Android dependencies.
 * Preserves per-frame transparency, disposal methods (0/1/2/3), interlacing,
 * and frame delays without the opaque black background limitation of Movie.
 */
object GifFrameDecoder {
    const val MAX_FRAMES = 120
    const val MAX_DIMENSION = 4096

    fun isGifHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 6) return false
        return bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte() &&
            (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
            bytes[5] == 'a'.code.toByte()
    }

    fun decode(bytes: ByteArray, maxFrames: Int = MAX_FRAMES): DecodedGif? {
        if (!isGifHeader(bytes) || bytes.size < 13) return null
        var pos = 6

        fun readU8(): Int = if (pos < bytes.size) bytes[pos++].toInt() and 0xFF else -1
        fun readU16(): Int {
            val lo = readU8()
            val hi = readU8()
            return if (lo < 0 || hi < 0) -1 else lo or (hi shl 8)
        }

        fun readColorTable(count: Int): IntArray? {
            if (pos + count * 3 > bytes.size) return null
            val table = IntArray(count)
            for (i in 0 until count) {
                val r = bytes[pos++].toInt() and 0xFF
                val g = bytes[pos++].toInt() and 0xFF
                val b = bytes[pos++].toInt() and 0xFF
                table[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            return table
        }

        fun skipSubBlocks() {
            while (pos < bytes.size) {
                val len = readU8()
                if (len <= 0) break
                pos = (pos + len).coerceAtMost(bytes.size)
            }
        }

        fun readSubBlocksData(): ByteArray {
            val chunks = ArrayList<ByteArray>()
            var total = 0
            while (pos < bytes.size) {
                val len = readU8()
                if (len <= 0) break
                val actual = len.coerceAtMost(bytes.size - pos)
                val chunk = bytes.copyOfRange(pos, pos + actual)
                chunks.add(chunk)
                total += actual
                pos += actual
            }
            val out = ByteArray(total)
            var off = 0
            for (c in chunks) {
                c.copyInto(out, off)
                off += c.size
            }
            return out
        }

        val screenW = readU16()
        val screenH = readU16()
        val lsdPacked = readU8()
        /* bgColorIndex = */ readU8()
        /* pixelAspect = */ readU8()
        if (screenW !in 1..MAX_DIMENSION || screenH !in 1..MAX_DIMENSION || lsdPacked < 0) return null

        val hasGct = (lsdPacked and 0x80) != 0
        val gctSize = 1 shl ((lsdPacked and 0x07) + 1)
        val gct = if (hasGct) readColorTable(gctSize) ?: return null else null

        val canvas = IntArray(screenW * screenH) // initialized to 0x00000000 (transparent)
        val frames = ArrayList<DecodedGifFrame>()

        // Pending Graphic Control Extension state
        var disposal = 0
        var hasTransparency = false
        var transparentIndex = -1
        var delayMs = 67

        while (pos < bytes.size) {
            when (val intro = readU8()) {
                0x3B, -1 -> break // Trailer or EOF
                0x21 -> {
                    val label = readU8()
                    if (label == 0xF9) {
                        val blockSize = readU8()
                        if (blockSize >= 4 && pos + blockSize <= bytes.size) {
                            val gcePacked = bytes[pos].toInt() and 0xFF
                            val delayCs = (bytes[pos + 1].toInt() and 0xFF) or
                                ((bytes[pos + 2].toInt() and 0xFF) shl 8)
                            val transIdx = bytes[pos + 3].toInt() and 0xFF
                            pos += blockSize

                            disposal = (gcePacked shr 2) and 0x07
                            hasTransparency = (gcePacked and 0x01) != 0
                            transparentIndex = if (hasTransparency) transIdx else -1
                            delayMs = if (delayCs < 2) 67 else delayCs * 10
                        }
                        skipSubBlocks()
                    } else {
                        skipSubBlocks()
                    }
                }
                0x2C -> {
                    val left = readU16()
                    val top = readU16()
                    val imgW = readU16()
                    val imgH = readU16()
                    val imgPacked = readU8()
                    if (left < 0 || top < 0 || imgW <= 0 || imgH <= 0 || imgPacked < 0) break

                    val hasLct = (imgPacked and 0x80) != 0
                    val interlaced = (imgPacked and 0x40) != 0
                    val lctSize = 1 shl ((imgPacked and 0x07) + 1)
                    val colorTable = if (hasLct) (readColorTable(lctSize) ?: break) else (gct ?: break)

                    val minCodeSize = readU8()
                    if (minCodeSize !in 2..11) {
                        skipSubBlocks()
                        break
                    }
                    val lzwData = readSubBlocksData()
                    val indices = decodeLzw(lzwData, minCodeSize, imgW * imgH)

                    val previousSnapshot = if (disposal == 3) canvas.copyOf() else null

                    // Map LZW pixel indices to canvas, supporting interlaced GIF pass order
                    if (!interlaced) {
                        for (ry in 0 until imgH) {
                            val cy = top + ry
                            if (cy !in 0 until screenH) continue
                            val srcRow = ry * imgW
                            val dstRow = cy * screenW
                            for (rx in 0 until imgW) {
                                val cx = left + rx
                                if (cx !in 0 until screenW) continue
                                val idx = indices[srcRow + rx]
                                if (hasTransparency && idx == transparentIndex) continue
                                if (idx in colorTable.indices) {
                                    canvas[dstRow + cx] = colorTable[idx]
                                }
                            }
                        }
                    } else {
                        val passStart = intArrayOf(0, 4, 2, 1)
                        val passStep = intArrayOf(8, 8, 4, 2)
                        var srcRowIdx = 0
                        for (pass in 0..3) {
                            var ry = passStart[pass]
                            while (ry < imgH && srcRowIdx < imgH) {
                                val cy = top + ry
                                if (cy in 0 until screenH) {
                                    val srcRow = srcRowIdx * imgW
                                    val dstRow = cy * screenW
                                    for (rx in 0 until imgW) {
                                        val cx = left + rx
                                        if (cx !in 0 until screenW) continue
                                        val idx = indices[srcRow + rx]
                                        if (hasTransparency && idx == transparentIndex) continue
                                        if (idx in colorTable.indices) {
                                            canvas[dstRow + cx] = colorTable[idx]
                                        }
                                    }
                                }
                                srcRowIdx++
                                ry += passStep[pass]
                            }
                        }
                    }

                    frames.add(DecodedGifFrame(pixels = canvas.copyOf(), durationMs = delayMs.coerceAtLeast(16)))

                    // Apply frame disposal method for subsequent frames
                    when (disposal) {
                        2 -> {
                            for (ry in 0 until imgH) {
                                val cy = top + ry
                                if (cy !in 0 until screenH) continue
                                val dstRow = cy * screenW
                                for (rx in 0 until imgW) {
                                    val cx = left + rx
                                    if (cx in 0 until screenW) {
                                        canvas[dstRow + cx] = 0
                                    }
                                }
                            }
                        }
                        3 -> previousSnapshot?.copyInto(canvas)
                    }

                    // Reset GCE state for next frame
                    disposal = 0
                    hasTransparency = false
                    transparentIndex = -1
                    delayMs = 67
                }
                else -> {
                    // Unknown separator; stop gracefully
                    break
                }
            }
        }

        if (frames.isEmpty()) return null
        val capped = if (frames.size > maxFrames && maxFrames > 0) {
            subsampleFrames(frames, maxFrames)
        } else {
            frames
        }
        return DecodedGif(width = screenW, height = screenH, frames = capped)
    }

    private fun subsampleFrames(frames: List<DecodedGifFrame>, targetCount: Int): List<DecodedGifFrame> {
        val totalDuration = frames.sumOf { it.durationMs }.coerceAtLeast(16)
        val out = ArrayList<DecodedGifFrame>(targetCount)
        val step = frames.size.toDouble() / targetCount.toDouble()
        for (i in 0 until targetCount) {
            val start = (i * step).toInt().coerceIn(0, frames.lastIndex)
            val end = ((i + 1) * step).toInt().coerceIn(start + 1, frames.size)
            val accDuration = if (i == targetCount - 1) {
                (totalDuration - out.sumOf { it.durationMs }).coerceAtLeast(16)
            } else {
                var sum = 0
                for (j in start until end) sum += frames[j].durationMs
                sum.coerceAtLeast(16)
            }
            out.add(DecodedGifFrame(pixels = frames[start].pixels, durationMs = accDuration))
        }
        return out
    }

    private fun decodeLzw(data: ByteArray, minCodeSize: Int, pixelCount: Int): IntArray {
        val out = IntArray(pixelCount)
        val maxStack = 4096
        val prefix = IntArray(maxStack)
        val suffix = IntArray(maxStack)
        val pixelStack = IntArray(maxStack + 1)

        val clearCode = 1 shl minCodeSize
        val endCode = clearCode + 1
        var available = clearCode + 2
        var oldCode = -1
        var codeSize = minCodeSize + 1
        var codeMask = (1 shl codeSize) - 1

        for (code in 0 until clearCode) {
            prefix[code] = 0
            suffix[code] = code
        }

        var datum = 0
        var bits = 0
        var dataPos = 0
        var first = 0
        var top = 0
        var outPos = 0

        while (outPos < pixelCount) {
            while (bits < codeSize) {
                if (dataPos >= data.size) {
                    if (top > 0) break else return out
                }
                datum = datum or ((data[dataPos++].toInt() and 0xFF) shl bits)
                bits += 8
            }
            if (bits < codeSize) break

            var code = datum and codeMask
            datum = datum shr codeSize
            bits -= codeSize

            if (code == endCode) break
            if (code == clearCode) {
                codeSize = minCodeSize + 1
                codeMask = (1 shl codeSize) - 1
                available = clearCode + 2
                oldCode = -1
                continue
            }
            if (oldCode == -1) {
                if (code < maxStack) {
                    val px = suffix[code]
                    out[outPos++] = px
                    first = px
                    oldCode = code
                }
                continue
            }

            val inCode = code
            if (code >= available) {
                if (top < maxStack) {
                    pixelStack[top++] = first
                }
                code = oldCode
            }
            while (code >= clearCode && code < maxStack && top < maxStack) {
                pixelStack[top++] = suffix[code]
                code = prefix[code]
            }
            if (code !in 0 until maxStack) break
            first = suffix[code] and 0xFF
            if (top < maxStack) {
                pixelStack[top++] = first
            }

            while (top > 0 && outPos < pixelCount) {
                out[outPos++] = pixelStack[--top]
            }

            if (available < maxStack) {
                prefix[available] = oldCode
                suffix[available] = first
                available++
                if ((available and codeMask) == 0 && available < maxStack && codeSize < 12) {
                    codeSize++
                    codeMask = (1 shl codeSize) - 1
                }
            }
            oldCode = inCode
        }

        return out
    }

    /**
     * Chooses a GPU-safe near-square grid (atlasWidth, atlasHeight <= maxAtlasDim).
     * Automatically increases stride (subsampling frames) if needed to fit inside maxAtlasDim.
     */
    fun computeAtlasGrid(
        frameWidth: Int,
        frameHeight: Int,
        frameCount: Int,
        maxAtlasDim: Int = MAX_DIMENSION,
    ): AtlasGrid? {
        if (frameWidth <= 0 || frameHeight <= 0 || frameCount <= 0) return null
        if (frameWidth > maxAtlasDim || frameHeight > maxAtlasDim) return null

        var stride = 1
        while (stride <= frameCount) {
            val kept = (frameCount + stride - 1) / stride
            val idealCols = ceil(sqrt(kept.toDouble() * frameHeight.toDouble() / frameWidth.toDouble())).toInt()
            val maxCols = (maxAtlasDim / frameWidth).coerceAtLeast(1)
            val cols = idealCols.coerceIn(1, minOf(kept, maxCols))
            val rows = (kept + cols - 1) / cols
            val atlasW = cols * frameWidth
            val atlasH = rows * frameHeight
            if (atlasW <= maxAtlasDim && atlasH <= maxAtlasDim) {
                return AtlasGrid(
                    cols = cols,
                    rows = rows,
                    atlasWidth = atlasW,
                    atlasHeight = atlasH,
                    stride = stride,
                )
            }
            stride++
        }
        return null
    }
}
