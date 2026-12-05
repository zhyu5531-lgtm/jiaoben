package com.yu.kaili.helper

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class TextMatch(val x: Int, val y: Int, val matchedText: String)

class TextRecognizerHelper {

    private val recognizer = TextRecognition.getClient(
        ChineseTextRecognizerOptions.Builder().build()
    )

    /**
     * 在指定百分比区域 (ROI) 内离线识别中文，返回匹配目标关键字的中心屏幕坐标
     */
    suspend fun findTextInRegion(
        screen: Bitmap,
        targetText: String,
        limitArea: String?
    ): TextMatch? {
        val screenW = screen.width
        val screenH = screen.height
        val rect = parseRect(limitArea, screenW, screenH)
        val rx = rect[0]
        val ry = rect[1]
        val rw = rect[2]
        val rh = rect[3]
        if (rw < 10 || rh < 10) return null

        val cropped = Bitmap.createBitmap(screen, rx, ry, rw, rh)
        val inputImage = InputImage.fromBitmap(cropped, 0)

        return try {
            suspendCancellableCoroutine { cont ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        var found: TextMatch? = null
                        for (block in visionText.textBlocks) {
                            for (line in block.lines) {
                                val normalized = line.text.replace(" ", "")
                                if (normalized.contains(targetText)) {
                                    val box = line.boundingBox
                                    if (box != null) {
                                        found = TextMatch(
                                            x = rx + box.centerX(),
                                            y = ry + box.centerY(),
                                            matchedText = line.text
                                        )
                                        break
                                    }
                                }
                            }
                            if (found != null) break
                        }
                        if (cont.isActive) cont.resume(found)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            }
        } finally {
            cropped.recycle()
        }
    }

    private fun parseRect(limitStr: String?, screenW: Int, screenH: Int): IntArray {
        if (limitStr.isNullOrBlank()) return intArrayOf(0, 0, screenW, screenH)
        val parts = limitStr.trim().split(Regex("\\s+"))
        if (parts.size < 4) return intArrayOf(0, 0, screenW, screenH)
        val p0 = parts[0].replace("%", "").toDoubleOrNull() ?: 0.0
        val p1 = parts[1].replace("%", "").toDoubleOrNull() ?: 0.0
        val p2 = parts[2].replace("%", "").toDoubleOrNull() ?: 100.0
        val p3 = parts[3].replace("%", "").toDoubleOrNull() ?: 100.0
        val x1 = (p0 / 100.0 * screenW).roundToInt().coerceIn(0, screenW - 1)
        val y1 = (p1 / 100.0 * screenH).roundToInt().coerceIn(0, screenH - 1)
        val x2 = (p2 / 100.0 * screenW).roundToInt().coerceIn(x1 + 1, screenW)
        val y2 = (p3 / 100.0 * screenH).roundToInt().coerceIn(y1 + 1, screenH)
        return intArrayOf(x1, y1, x2 - x1, y2 - y1)
    }
}
