package com.yu.kaili.helper

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 跨设备分辨率与比例自适应换算器：
 * - 基准：16:9 竖屏 (1440 x 2560)
 * - 主流全面屏手机 (19.5:9 / 20:9 / 21:9)：按宽度缩放，上下按锚点(顶/中/底)对齐
 * - 平板 (16:10 / 4:3)：按高度缩放，左右按锚点(左/中/右)对齐
 */
enum class AnchorH { LEFT, CENTER, RIGHT }
enum class AnchorV { TOP, CENTER, BOTTOM }

object ScreenAdapter {
    const val BASE_W = 1440.0
    const val BASE_H = 2560.0

    fun uiScale(screenW: Int, screenH: Int): Double {
        return min(screenW.toDouble() / BASE_W, screenH.toDouble() / BASE_H)
    }

    /**
     * 将 16:9 基准百分比 ROI ("x1% y1% x2% y2%") 换算到当前设备的实际像素矩形 [x, y, w, h]
     */
    fun mapPercentRect(
        limitStr: String?,
        screenW: Int,
        screenH: Int,
        anchorH: AnchorH = AnchorH.CENTER,
        anchorV: AnchorV = AnchorV.CENTER,
        baseExpandPercent: Double = 1.5
    ): IntArray {
        if (limitStr.isNullOrBlank()) return intArrayOf(0, 0, screenW, screenH)
        val parts = limitStr.trim().split(Regex("\\s+"))
        if (parts.size < 4) return intArrayOf(0, 0, screenW, screenH)

        val p0 = parts[0].replace("%", "").toDoubleOrNull() ?: 0.0
        val p1 = parts[1].replace("%", "").toDoubleOrNull() ?: 0.0
        val p2 = parts[2].replace("%", "").toDoubleOrNull() ?: 100.0
        val p3 = parts[3].replace("%", "").toDoubleOrNull() ?: 100.0

        val scale = uiScale(screenW, screenH)
        val refW = BASE_W * scale
        val refH = BASE_H * scale
        val extraX = (screenW - refW).coerceAtLeast(0.0)
        val extraY = (screenH - refH).coerceAtLeast(0.0)

        // 若屏幕比例偏离 16:9（如 20:9 手机或 16:10 平板），自动额外放宽边界以兼容异形屏/状态栏差异
        val aspectRatio = screenH.toDouble() / screenW.toDouble().coerceAtLeast(1.0)
        val isNon16x9 = abs(aspectRatio - (16.0 / 9.0)) > 0.08
        val expand = if (isNon16x9) baseExpandPercent + 1.5 else baseExpandPercent

        val offX = when (anchorH) {
            AnchorH.LEFT -> 0.0
            AnchorH.CENTER -> extraX / 2.0
            AnchorH.RIGHT -> extraX
        }
        val offY = when (anchorV) {
            AnchorV.TOP -> 0.0
            AnchorV.CENTER -> extraY / 2.0
            AnchorV.BOTTOM -> extraY
        }

        val ep0 = (p0 - expand).coerceAtLeast(0.0)
        val ep1 = (p1 - expand).coerceAtLeast(0.0)
        val ep2 = (p2 + expand).coerceAtMost(100.0)
        val ep3 = (p3 + expand).coerceAtMost(100.0)

        val x1 = (offX + ep0 / 100.0 * refW).roundToInt().coerceIn(0, screenW - 1)
        val y1 = (offY + ep1 / 100.0 * refH).roundToInt().coerceIn(0, screenH - 1)
        val x2 = (offX + ep2 / 100.0 * refW).roundToInt().coerceIn(x1 + 1, screenW)
        val y2 = (offY + ep3 / 100.0 * refH).roundToInt().coerceIn(y1 + 1, screenH)
        return intArrayOf(x1, y1, x2 - x1, y2 - y1)
    }
}
