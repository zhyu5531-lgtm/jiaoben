package com.yu.kaili.helper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class MatchResult(val x: Int, val y: Int, val score: Double, val matched: Boolean = true)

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
     * 升级版 ZNCC (零均值归一化互相关，等价于 OpenCV TM_CCOEFF_NORMED) + 色彩一致性校验
     * 彻底解决纯色背景误识别白叉（步骤 06）的问题！
     */
    fun findTemplate(
        screen: Bitmap,
        tplName: String,
        baseScreenW: Int = 1440,
        limitArea: String? = null,
        threshold: Double = 0.80
    ): MatchResult? {
        val detail = findTemplateDetailed(screen, tplName, baseScreenW, limitArea, threshold)
        return if (detail != null && detail.matched) detail else null
    }

    fun findTemplateDetailed(
        screen: Bitmap,
        tplName: String,
        baseScreenW: Int = 1440,
        limitArea: String? = null,
        threshold: Double = 0.80
    ): MatchResult? {
        val rawTpl = loadTemplate(tplName) ?: return null
        val screenW = screen.width
        val screenH = screen.height
        val baseScale = screenW.toDouble() / baseScreenW.toDouble()

        val rect = parsePercentRect(limitArea, screenW, screenH, expandYPercent = 1.5)
        val rx = rect[0]
        val ry = rect[1]
        val rw = rect[2]
        val rh = rect[3]

        val roiPixels = IntArray(rw * rh)
        screen.getPixels(roiPixels, 0, rw, rx, ry, rw, rh)

        val scales = listOf(baseScale, baseScale * 0.95, baseScale * 1.05)
        var bestOverall: MatchResult? = null

        for (sc in scales) {
            val tplW = max(8, (rawTpl.width * sc).roundToInt())
            val tplH = max(8, (rawTpl.height * sc).roundToInt())
            if (rw < tplW || rh < tplH) continue

            val tpl = if (abs(sc - 1.0) > 0.02) {
                Bitmap.createScaledBitmap(rawTpl, tplW, tplH, true)
            } else {
                rawTpl
            }

            val res = matchSingleScaleZncc(roiPixels, rw, rh, rx, ry, tpl, threshold)
            if (tpl !== rawTpl) tpl.recycle()

            if (res != null) {
                if (bestOverall == null || res.score > bestOverall.score) {
                    bestOverall = res
                }
                if (res.matched) return res
            }
        }
        return bestOverall
    }

    private fun matchSingleScaleZncc(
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
                val score = computeZnccScore(roiPixels, rw, dx, dy, tplPixels, tw, th, sampleStep)
                if (score > bestCoarseScore) {
                    bestCoarseScore = score
                    bestCoarseX = dx
                    bestCoarseY = dy
                }
                dx += 3
            }
            dy += 3
        }

        // 精细搜索最佳点附近 ±3px
        var bestFineScore = bestCoarseScore
        var bestFineX = bestCoarseX
        var bestFineY = bestCoarseY
        val fineStep = max(1, sampleStep / 2)

        for (fy in max(0, bestCoarseY - 3)..min(maxDy, bestCoarseY + 3)) {
            for (fx in max(0, bestCoarseX - 3)..min(maxDx, bestCoarseX + 3)) {
                val score = computeZnccScore(roiPixels, rw, fx, fy, tplPixels, tw, th, fineStep)
                if (score > bestFineScore) {
                    bestFineScore = score
                    bestFineX = fx
                    bestFineY = fy
                }
            }
        }

        val cx = rx + bestFineX + tw / 2
        val cy = ry + bestFineY + th / 2
        return MatchResult(cx, cy, bestFineScore, bestFineScore >= threshold)
    }

    /**
     * 综合 ZNCC 结构相关系数 (70%) + RGB 绝对色差相似度 (30%)
     * 既防纯色背景误触，又防反色/异色图形误触
     */
    private fun computeZnccScore(
        roi: IntArray, roiStride: Int,
        startX: Int, startY: Int,
        tpl: IntArray, tw: Int, th: Int,
        step: Int
    ): Double {
        var sumR = 0.0
        var sumT = 0.0
        var sumRR = 0.0
        var sumTT = 0.0
        var sumRT = 0.0
        var colorDiffSum = 0L
        var n = 0

        var y = 0
        while (y < th) {
            val roiRow = (startY + y) * roiStride + startX
            val tplRow = y * tw
            var x = 0
            while (x < tw) {
                val c1 = roi[roiRow + x]
                val c2 = tpl[tplRow + x]

                val r1 = (c1 shr 16) and 0xFF
                val g1 = (c1 shr 8) and 0xFF
                val b1 = c1 and 0xFF

                val r2 = (c2 shr 16) and 0xFF
                val g2 = (c2 shr 8) and 0xFF
                val b2 = c2 and 0xFF

                val l1 = 0.299 * r1 + 0.587 * g1 + 0.114 * b1
                val l2 = 0.299 * r2 + 0.587 * g2 + 0.114 * b2

                sumR += l1
                sumT += l2
                sumRR += l1 * l1
                sumTT += l2 * l2
                sumRT += l1 * l2

                colorDiffSum += abs(r1 - r2) + abs(g1 - g2) + abs(b1 - b2)
                n++
                x += step
            }
            y += step
        }

        if (n < 4) return 0.0
        val meanR = sumR / n
        val meanT = sumT / n
        val varR = sumRR - n * meanR * meanR
        val varT = sumTT - n * meanT * meanT

        // 如果屏幕局部是一片毫无纹理的纯色背景，直接判 0，杜绝误触
        if (varR < 15.0 * n || varT < 15.0 * n) return 0.0

        val cov = sumRT - n * meanR * meanT
        val zncc = (cov / sqrt(varR * varT)).coerceIn(0.0, 1.0)
        val colorSim = (1.0 - colorDiffSum.toDouble() / (n * 765.0)).coerceIn(0.0, 1.0)
        return 0.70 * zncc + 0.30 * colorSim
    }

    fun checkColorInRegion(
        screen: Bitmap,
        limitArea: String,
        targetHex: String = "#5691cb",
        similarPercent: Int = 72
    ): Boolean {
        val targetColor = try { Color.parseColor(targetHex) } catch (_: Exception) { Color.parseColor("#5691cb") }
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
