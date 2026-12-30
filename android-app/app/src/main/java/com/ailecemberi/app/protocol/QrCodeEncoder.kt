package com.ailecemberi.app.protocol

import android.graphics.Bitmap
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level L, Versions 1..10).
 * Zero external dependencies — generates crisp offline QR codes for AC1|... family location packets.
 */
object QrCodeEncoder {
    // Version 1..10 Error Correction Level L parameters:
    // (totalCodewords, ecCodewordsPerBlock, numBlocksGroup1, dataCodewordsGroup1, numBlocksGroup2, dataCodewordsGroup2)
    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int,
        val g2Data: Int,
        val alignmentCenters: IntArray
    ) {
        val totalDataCodewords: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
        val size: Int get() = 17 + version * 4
    }

    private val VERSIONS = listOf(
        VersionSpec(1, 26, 7, 1, 19, 0, 0, intArrayOf()),
        VersionSpec(2, 44, 10, 1, 34, 0, 0, intArrayOf(6, 18)),
        VersionSpec(3, 70, 15, 1, 55, 0, 0, intArrayOf(6, 22)),
        VersionSpec(4, 100, 20, 1, 80, 0, 0, intArrayOf(6, 26)),
        VersionSpec(5, 134, 26, 1, 108, 0, 0, intArrayOf(6, 30)),
        VersionSpec(6, 172, 18, 2, 68, 0, 0, intArrayOf(6, 34)),
        VersionSpec(7, 196, 20, 2, 78, 0, 0, intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 24, 2, 97, 0, 0, intArrayOf(6, 24, 42)),
        VersionSpec(9, 292, 30, 2, 116, 0, 0, intArrayOf(6, 26, 46)),
        VersionSpec(10, 346, 18, 2, 68, 2, 69, intArrayOf(6, 28, 50))
    )

    // Precomputed GF(256) log/exp tables with primitive polynomial 0x11D
    private val gfExp = IntArray(512)
    private val gfLog = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            gfExp[i] = x
            gfLog[x] = i
            x = x shl 1
            if (x >= 256) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            gfExp[i] = gfExp[i - 255]
        }
    }

    fun encodeMatrix(text: String): Array<BooleanArray>? {
        val dataBytes = text.toByteArray(StandardCharsets.UTF_8)
        val spec = VERSIONS.firstOrNull { v ->
            val countBits = if (v.version <= 9) 8 else 16
            val neededBits = 4 + countBits + dataBytes.size * 8
            (neededBits + 7) / 8 <= v.totalDataCodewords
        } ?: return null

        val dataCodewords = buildDataCodewords(dataBytes, spec)
        val allCodewords = interleaveWithEcc(dataCodewords, spec)
        return buildBestMaskedMatrix(allCodewords, spec)
    }

    fun renderBitmap(
        text: String,
        pixelSize: Int = 512,
        darkColor: Int = 0xFF0F4C3A.toInt(),
        lightColor: Int = 0xFFFFFFFF.toInt()
    ): Bitmap? {
        val matrix = encodeMatrix(text) ?: return null
        val n = matrix.size
        val quiet = 4
        val totalModules = n + quiet * 2
        val scale = (pixelSize / totalModules).coerceAtLeast(1)
        val bmpSize = totalModules * scale
        val pixels = IntArray(bmpSize * bmpSize) { lightColor }

        for (y in 0 until n) {
            for (x in 0 until n) {
                if (matrix[y][x]) {
                    val startX = (x + quiet) * scale
                    val startY = (y + quiet) * scale
                    for (dy in 0 until scale) {
                        val rowOffset = (startY + dy) * bmpSize + startX
                        for (dx in 0 until scale) {
                            pixels[rowOffset + dx] = darkColor
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, bmpSize, bmpSize, Bitmap.Config.ARGB_8888)
    }

    private fun buildDataCodewords(data: ByteArray, spec: VersionSpec): IntArray {
        val bits = mutableListOf<Int>()
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        // Mode indicator: Byte mode = 0100
        appendBits(0b0100, 4)
        // Character count indicator
        val countBits = if (spec.version <= 9) 8 else 16
        appendBits(data.size, countBits)
        // Data bytes
        for (b in data) {
            appendBits(b.toInt() and 0xFF, 8)
        }
        val capacityBits = spec.totalDataCodewords * 8
        // Terminator (up to 4 zeros)
        val terminatorLen = minOf(4, capacityBits - bits.size)
        repeat(terminatorLen) { bits.add(0) }
        // Pad to byte boundary
        while (bits.size % 8 != 0) bits.add(0)

        val out = IntArray(spec.totalDataCodewords)
        val byteCount = bits.size / 8
        for (i in 0 until byteCount) {
            var v = 0
            for (b in 0 until 8) {
                v = (v shl 1) or bits[i * 8 + b]
            }
            out[i] = v
        }
        // Pad codewords alternating 0xEC, 0x11
        var padIdx = byteCount
        var toggle = true
        while (padIdx < out.size) {
            out[padIdx++] = if (toggle) 0xEC else 0x11
            toggle = !toggle
        }
        return out
    }

    private fun interleaveWithEcc(data: IntArray, spec: VersionSpec): IntArray {
        val gen = rsGeneratorPoly(spec.ecPerBlock)
        val dataBlocks = mutableListOf<IntArray>()
        val ecBlocks = mutableListOf<IntArray>()
        var offset = 0
        repeat(spec.g1Blocks) {
            val block = data.copyOfRange(offset, offset + spec.g1Data)
            offset += spec.g1Data
            dataBlocks.add(block)
            ecBlocks.add(rsComputeEcc(block, gen, spec.ecPerBlock))
        }
        repeat(spec.g2Blocks) {
            val block = data.copyOfRange(offset, offset + spec.g2Data)
            offset += spec.g2Data
            dataBlocks.add(block)
            ecBlocks.add(rsComputeEcc(block, gen, spec.ecPerBlock))
        }

        val result = IntArray(spec.totalCodewords)
        var pos = 0
        val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
        for (i in 0 until maxDataLen) {
            for (b in dataBlocks) {
                if (i < b.size) result[pos++] = b[i]
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (ec in ecBlocks) {
                result[pos++] = ec[i]
            }
        }
        return result
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return gfExp[gfLog[a] + gfLog[b]]
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = gfExp[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    private fun rsComputeEcc(data: IntArray, gen: IntArray, ecLen: Int): IntArray {
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = b xor rem[0]
            System.arraycopy(rem, 1, rem, 0, ecLen - 1)
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (i in 0 until ecLen) {
                    rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
                }
            }
        }
        return rem
    }

    private fun buildBestMaskedMatrix(codewords: IntArray, spec: VersionSpec): Array<BooleanArray> {
        val n = spec.size
        val base = Array(n) { BooleanArray(n) }
        val isFunc = Array(n) { BooleanArray(n) }

        fun setFunc(r: Int, c: Int, v: Boolean) {
            if (r in 0 until n && c in 0 until n) {
                base[r][c] = v
                isFunc[r][c] = true
            }
        }

        // Finder patterns + separators
        fun drawFinder(top: Int, left: Int) {
            for (dy in -1..7) {
                for (dx in -1..7) {
                    val r = top + dy
                    val c = left + dx
                    if (r !in 0 until n || c !in 0 until n) continue
                    val dark = dy in 0..6 && dx in 0..6 && (
                        dy == 0 || dy == 6 || dx == 0 || dx == 6 || (dy in 2..4 && dx in 2..4)
                        )
                    setFunc(r, c, dark)
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, n - 7)
        drawFinder(n - 7, 0)

        // Timing patterns
        for (i in 8 until n - 8) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // Alignment patterns
        val centers = spec.alignmentCenters
        for (cy in centers) {
            for (cx in centers) {
                val overlapsFinder = (cy == 6 && cx == 6) ||
                    (cy == 6 && cx == n - 7) ||
                    (cy == n - 7 && cx == 6)
                if (overlapsFinder) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dy), kotlin.math.abs(dx))
                        setFunc(cy + dy, cx + dx, dist != 1)
                    }
                }
            }
        }

        // Reserve format info areas & dark module
        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0 until 8) setFunc(8, n - 1 - i, false)
        for (i in 0 until 7) setFunc(n - 1 - i, 8, false)
        setFunc(n - 8, 8, true) // Dark module

        // Version info (versions >= 7)
        if (spec.version >= 7) {
            val vBits = computeVersionInfo(spec.version)
            for (i in 0 until 18) {
                val bit = ((vBits ushr i) and 1) == 1
                val a = n - 11 + (i % 3)
                val b = i / 3
                setFunc(a, b, bit)
                setFunc(b, a, bit)
            }
        }

        // Place data bits in zigzag columns
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var col = n - 1
        var upward = true
        while (col > 0) {
            if (col == 6) col-- // Skip vertical timing column
            for (step in 0 until n) {
                val r = if (upward) n - 1 - step else step
                for (dx in 0..1) {
                    val c = col - dx
                    if (!isFunc[r][c]) {
                        val bit = if (bitIdx < totalBits) {
                            ((codewords[bitIdx ushr 3] ushr (7 - (bitIdx and 7))) and 1) == 1
                        } else false
                        base[r][c] = bit
                        bitIdx++
                    }
                }
            }
            col -= 2
            upward = !upward
        }

        // Evaluate all 8 mask patterns and pick lowest penalty
        var bestMatrix = base
        var bestPenalty = Int.MAX_VALUE
        for (mask in 0..7) {
            val candidate = Array(n) { r ->
                BooleanArray(n) { c ->
                    val invert = !isFunc[r][c] && shouldMaskInvert(mask, r, c)
                    if (invert) !base[r][c] else base[r][c]
                }
            }
            applyFormatBits(candidate, mask)
            val penalty = computePenalty(candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMatrix = candidate
            }
        }
        return bestMatrix
    }

    private fun shouldMaskInvert(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2 + (r * c) % 3) == 0
        6 -> (((r * c) % 2 + (r * c) % 3) % 2) == 0
        7 -> (((r + c) % 2 + (r * c) % 3) % 2) == 0
        else -> false
    }

    private fun applyFormatBits(m: Array<BooleanArray>, mask: Int) {
        // Error correction L = 01
        val data = (0b01 shl 3) or mask
        var rem = data
        repeat(10) { rem = (rem shl 1) xor (if ((rem ushr 9) != 0) 0x537 else 0) }
        val bits = ((data shl 10) or rem) xor 0x5412
        val n = m.size

        for (i in 0..5) m[i][8] = ((bits ushr i) and 1) == 1
        m[7][8] = ((bits ushr 6) and 1) == 1
        m[8][8] = ((bits ushr 7) and 1) == 1
        m[8][7] = ((bits ushr 8) and 1) == 1
        for (i in 9..14) m[8][14 - i] = ((bits ushr i) and 1) == 1

        for (i in 0..7) m[8][n - 1 - i] = ((bits ushr i) and 1) == 1
        for (i in 8..14) m[n - 15 + i][8] = ((bits ushr i) and 1) == 1
    }

    private fun computeVersionInfo(version: Int): Int {
        var rem = version
        repeat(12) { rem = (rem shl 1) xor (if ((rem ushr 11) != 0) 0x1F25 else 0) }
        return (version shl 12) or rem
    }

    private fun computePenalty(m: Array<BooleanArray>): Int {
        val n = m.size
        var score = 0
        // Adjacent runs in rows and columns
        for (r in 0 until n) {
            var runLen = 1
            for (c in 1 until n) {
                if (m[r][c] == m[r][c - 1]) {
                    runLen++
                    if (runLen == 5) score += 3 else if (runLen > 5) score += 1
                } else runLen = 1
            }
        }
        for (c in 0 until n) {
            var runLen = 1
            for (r in 1 until n) {
                if (m[r][c] == m[r - 1][c]) {
                    runLen++
                    if (runLen == 5) score += 3 else if (runLen > 5) score += 1
                } else runLen = 1
            }
        }
        // 2x2 blocks
        for (r in 0 until n - 1) {
            for (c in 0 until n - 1) {
                val v = m[r][c]
                if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) {
                    score += 3
                }
            }
        }
        return score
    }
}
