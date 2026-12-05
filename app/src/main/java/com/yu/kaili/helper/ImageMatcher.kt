package com.yu.kaili.helper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class MatchResult(val x: Int, val y: Int, val score: Double)

class ImageMatcher(private val context: Context) {

    private val templateCache = mutableMapOf<String, Bitmap>()

    fun loadTemplate(fileName: String): Bitmap? {
        templateCache[fileName]?.let { return it }
        return try {
            context.assets.open("templates/$fileName").use { stream ->
                BitmapFactory.decodeStream(stream)?.also {
                    templateCache[fileName] = it
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    fun parsePercentRect(limitStr: String?, screenW: Int, screenH: Int, expandYPercent: Double = 0.0): IntArray {
        if (limitStr.isNullOrBlank()) return intArrayOf(0, 0, screenW, screenH)
        val parts = limitStr.trim().split(Regex("\\s+"))
        if (parts.size < 4) return intArrayOf(0, 0, screenW, screenH)
        val p0 = parts[0].replace("%", "").toDoubleOrNull() ?: 0.0
        val p1 = ((parts[1].replace("%", "").toDoubleOrNull() ?: 0.0) - expandYPercent).coerceAtLeast(0.0)
        val p2 = parts[2].replace("%", "").toDoubleOrNull() ?: 100.0
        val p3 = ((parts[3].replace("%", "").toDoubleOrNull() ?: 100.0) + expandYPercent).coerceAtMost(100.0)
        val x1 = (p0 / 100.0 * screenW).roundToInt().coerceIn(0, screenW - 1)
        val y1 = (p1 / 100.0 * screenH).roundToInt().coerceIn(0, screenH - 1)
        val x2 = (p2 / 100.0 * screenW).roundToInt().coerceIn(x1 + 1, screenW)
        val y2 = (p3 / 100.0 * screenH).roundToInt().coerceIn(y1 + 1, screenH)
        return intArrayOf(x1, y1, x2 - x1, y2 - y1)
    }

    /**
     * 基于 1440x2560 (2K 16:9) 模板的自适应缩放匹配，支持粗精两阶段检索
     */
    fun findTemplate(
        screen: Bitmap,
        tplName: String,
        baseScreenW: Int = 1440,
        limitArea: String? = null,
        threshold: Double = 0.82
    ): MatchResult? {
        val rawTpl = loadTemplate(tplName) ?: return null
        val screenW = screen.width
        val screenH = screen.height
        val baseScale = screenW.toDouble() / baseScreenW.toDouble()

        val rect = parsePercentRect(limitArea, screenW, screenH, expandYPercent = 2.0)
        val rx = rect[0]
        val ry = rect[1]
        val rw = rect[2]
        val rh = rect[3]

        val roiPixels = IntArray(rw * rh)
        screen.getPixels(roiPixels, 0, rw, rx, ry, rw, rh)

        // 先测基准缩放，若不中再微调 ±5% 兼容不同 DPI
        val scales = listOf(baseScale, baseScale * 0.95, baseScale * 1.05)
        for (sc in scales) {
            val tplW = max(8, (rawTpl.width * sc).roundToInt())
            val tplH = max(8, (rawTpl.height * sc).roundToInt())
            if (rw < tplW || rh < tplH) continue

            val tpl = if (abs(sc - 1.0) > 0.02) {
                Bitmap.createScaledBitmap(rawTpl, tplW, tplH, true)
            } else {
                rawTpl
            }

            val res = matchSingleScale(roiPixels, rw, rh, rx, ry, tpl, threshold)
            if (tpl !== rawTpl) tpl.recycle()
            if (res != null) return res
        }
        return null
    }

    private fun matchSingleScale(
        roiPixels: IntArray, rw: Int, rh: Int, rx: Int, ry: Int,
        tpl: Bitmap, threshold: Double
    ): MatchResult? {
        val tw = tpl.width
        val th = tpl.height
        val tplPixels = IntArray(tw * th)
        tpl.getPixels(tplPixels, 0, tw, 0, 0, tw, th)

        val sampleStep = max(2, min(tw, th) / 10)
        var bestCoarseScore = -1.0
        var bestCoarseX = 0
        var bestCoarseY = 0

        val maxDx = rw - tw
        val maxDy = rh - th

        var dy = 0
        while (dy <= maxDy) {
            var dx = 0
            while (dx <= maxDx) {
                val score = computePatchSimilarity(roiPixels, rw, dx, dy, tplPixels, tw, th, sampleStep)
                if (score > bestCoarseScore) {
                    bestCoarseScore = score
                    bestCoarseX = dx
                    bestCoarseY = dy
                }
                dx += 3
            }
            dy += 3
        }

        if (bestCoarseScore < threshold - 0.08) return null

        var bestFineScore = -1.0
        var bestFineX = bestCoarseX
        var bestFineY = bestCoarseY
        val fineStep = max(1, sampleStep / 2)

        for (fy in max(0, bestCoarseY - 4)..min(maxDy, bestCoarseY + 4)) {
            for (fx in max(0, bestCoarseX - 4)..min(maxDx, bestCoarseX + 4)) {
                val score = computePatchSimilarity(roiPixels, rw, fx, fy, tplPixels, tw, th, fineStep)
                if (score > bestFineScore) {
                    bestFineScore = score
                    bestFineX = fx
                    bestFineY = fy
                }
            }
        }

        return if (bestFineScore >= threshold) {
            MatchResult(rx + bestFineX + tw / 2, ry + bestFineY + th / 2, bestFineScore)
        } else null
    }

    private fun computePatchSimilarity(
        roi: IntArray, roiStride: Int,
        startX: Int, startY: Int,
        tpl: IntArray, tw: Int, th: Int,
        step: Int
    ): Double {
        var diffSum = 0L
        var count = 0
        var y = 0
        while (y < th) {
            val roiRowOffset = (startY + y) * roiStride + startX
            val tplRowOffset = y * tw
            var x = 0
            while (x < tw) {
                val c1 = roi[roiRowOffset + x]
                val c2 = tpl[tplRowOffset + x]
                val dr = abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
                val dg = abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
                val db = abs((c1 and 0xFF) - (c2 and 0xFF))
                diffSum += (dr + dg + db)
                count++
                x += step
            }
            y += step
        }
        if (count == 0) return 0.0
        return 1.0 - (diffSum.toDouble() / (count * 765.0))
    }

    fun checkColorInRegion(
        screen: Bitmap,
        limitArea: String,
        targetHex: String = "#5691cb",
        similarPercent: Int = 72
    ): Boolean {
        val targetColor = Color.parseColor(targetHex)
        val tr = Color.red(targetColor)
        val tg = Color.green(targetColor)
        val tb = Color.blue(targetColor)
        val maxAllowedDiff = ((100 - similarPercent) / 100.0 * 255.0).roundToInt()

        val rect = parsePercentRect(limitArea, screen.width, screen.height)
        val pixels = IntArray(rect[2] * rect[3])
        screen.getPixels(pixels, 0, rect[2], rect[0], rect[1], rect[2], rect[3])
        for (i in pixels.indices step 2) {
            val c = pixels[i]
            if (abs(Color.red(c) - tr) <= maxAllowedDiff &&
                abs(Color.green(c) - tg) <= maxAllowedDiff &&
                abs(Color.blue(c) - tb) <= maxAllowedDiff
            ) {
                return true
            }
        }
        return false
    }
}
