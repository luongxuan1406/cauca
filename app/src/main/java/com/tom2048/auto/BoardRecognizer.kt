package com.tom2048.auto

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Recognizes the 4x4 2048 board from a screenshot using:
 * 1) Empty-cell detection via color variance
 * 2) ML Kit OCR on upscaled non-empty cells
 * 3) Learned per-value RGB color fallback if OCR misses a tile
 */
class BoardRecognizer {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val learnedColors = mutableMapOf<Int, IntArray>()

    suspend fun recognize(screen: Bitmap, gridRect: Rect): IntArray = coroutineScope {
        val result = IntArray(16)
        val safeLeft = gridRect.left.coerceIn(0, screen.width - 4)
        val safeTop = gridRect.top.coerceIn(0, screen.height - 4)
        val safeW = gridRect.width().coerceIn(4, screen.width - safeLeft)
        val safeH = gridRect.height().coerceIn(4, screen.height - safeTop)

        val cellW = safeW / 4f
        val cellH = safeH / 4f

        val jobs = (0 until 16).map { idx ->
            async {
                val row = idx / 4
                val col = idx % 4
                val cx = (safeLeft + col * cellW).toInt()
                val cy = (safeTop + row * cellH).toInt()
                val marginX = (cellW * 0.14f).toInt()
                val marginY = (cellH * 0.14f).toInt()
                val w = (cellW - marginX * 2).toInt().coerceAtLeast(8)
                val h = (cellH - marginY * 2).toInt().coerceAtLeast(8)

                val crop = Bitmap.createBitmap(
                    screen,
                    (cx + marginX).coerceIn(0, screen.width - w),
                    (cy + marginY).coerceIn(0, screen.height - h),
                    w,
                    h
                )

                val stats = analyzeCell(crop)
                if (stats.isEmpty) {
                    crop.recycle()
                    return@async idx to 0
                }

                // Upscale 2x so ML Kit reads small tile digits reliably
                val scaled = Bitmap.createScaledBitmap(crop, w * 2, h * 2, true)
                val ocrText = runOcr(scaled)
                scaled.recycle()
                crop.recycle()

                val parsed = parseTileValue(ocrText)
                if (parsed > 0) {
                    synchronized(learnedColors) {
                        learnedColors[parsed] = stats.avgRgb
                    }
                    idx to parsed
                } else {
                    val fallback = matchLearnedColor(stats.avgRgb)
                    idx to fallback
                }
            }
        }

        for ((idx, value) in jobs.awaitAll()) {
            result[idx] = value
        }
        result
    }

    private data class CellStats(val isEmpty: Boolean, val avgRgb: IntArray)

    private fun analyzeCell(cell: Bitmap): CellStats {
        val w = cell.width
        val h = cell.height
        val pixels = IntArray(w * h)
        cell.getPixels(pixels, 0, w, 0, 0, w, h)

        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        val step = 2
        var count = 0

        for (y in 0 until h step step) {
            for (x in 0 until w step step) {
                val p = pixels[y * w + x]
                sumR += Color.red(p)
                sumG += Color.green(p)
                sumB += Color.blue(p)
                count++
            }
        }
        if (count == 0) return CellStats(true, intArrayOf(0, 0, 0))

        val avgR = (sumR / count).toInt()
        val avgG = (sumG / count).toInt()
        val avgB = (sumB / count).toInt()

        // Measure how many pixels differ significantly from background (digit/icon pixels)
        var contrastPixels = 0
        for (y in 0 until h step step) {
            for (x in 0 until w step step) {
                val p = pixels[y * w + x]
                val diff = abs(Color.red(p) - avgR) +
                    abs(Color.green(p) - avgG) +
                    abs(Color.blue(p) - avgB)
                if (diff > 75) contrastPixels++
            }
        }

        val contrastRatio = contrastPixels.toFloat() / count
        // Empty tiles are almost uniform solid color
        val isEmpty = contrastRatio < 0.03f
        return CellStats(isEmpty, intArrayOf(avgR, avgG, avgB))
    }

    private suspend fun runOcr(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                if (cont.isActive) cont.resume(visionText.text)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume("")
            }
    }

    private fun parseTileValue(raw: String): Int {
        if (raw.isBlank()) return 0
        val normalized = raw
            .replace("O", "0")
            .replace("o", "0")
            .replace("I", "1")
            .replace("l", "1")
            .replace("Z", "2")
            .replace("S", "5")
            .replace("s", "5")
            .replace("B", "8")
            .filter { it.isDigit() }

        val num = normalized.toIntOrNull() ?: return 0
        // Valid 2048 powers of 2 from 2 to 16384
        return if (num >= 2 && (num and (num - 1)) == 0 && num <= 16384) num else 0
    }

    private fun matchLearnedColor(rgb: IntArray): Int {
        synchronized(learnedColors) {
            if (learnedColors.isEmpty()) return 0
            var bestVal = 0
            var bestDist = Double.MAX_VALUE
            for ((value, ref) in learnedColors) {
                val dr = (rgb[0] - ref[0]).toDouble()
                val dg = (rgb[1] - ref[1]).toDouble()
                val db = (rgb[2] - ref[2]).toDouble()
                val dist = sqrt(dr * dr + dg * dg + db * db)
                if (dist < bestDist) {
                    bestDist = dist
                    bestVal = value
                }
            }
            return if (bestDist < 38.0) bestVal else 0
        }
    }

    fun close() {
        recognizer.close()
    }
}
