package com.yu.kaili.helper

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

data class BotConfig(
    val queueMax6: Boolean = false,
    val saveStamina: Boolean = true,
    val randomOffset: Boolean = true,
    val threshold: Double = 0.82
)

class KailiScriptEngine(
    context: Context,
    private val screenProvider: () -> Bitmap?,
    private val statusCallback: (String, Int) -> Unit
) {
    private val matcher = ImageMatcher(context)
    private val ocr = TextRecognizerHelper()
    private var job: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    var isRunning = false
        private set
    var loopCount = 0
        private set

    fun start(config: BotConfig) {
        if (isRunning) return
        isRunning = true
        job = scope.launch {
            statusCallback("准备启动...", loopCount)
            delay(1200)
            while (isActive && isRunning) {
                try {
                    runSingleCycle(config)
                    loopCount++
                } catch (e: CancellationException) {
                    break
                } catch (e: Exception) {
                    statusCallback("异常: ${e.message}", loopCount)
                    delay(1000)
                }
            }
            statusCallback("已暂停", loopCount)
        }
    }

    fun stop() {
        isRunning = false
        job?.cancel()
        statusCallback("已停止", loopCount)
    }

    private suspend fun waitSec(seconds: Double, config: BotConfig) {
        val baseMs = (seconds * 1000).toLong()
        val extra = if (config.randomOffset) Random.nextLong(40L, 150L) else 0L
        delay(baseMs + extra)
    }

    private fun tapPercent(px: Double, py: Double, screenW: Int, screenH: Int, config: BotConfig) {
        val x = (px / 100.0 * screenW).roundToInt()
        val y = (py / 100.0 * screenH).roundToInt()
        AutoClickAccessibilityService.instance?.performTap(x, y, config.randomOffset)
    }

    private fun tapPoint(x: Int, y: Int, config: BotConfig) {
        AutoClickAccessibilityService.instance?.performTap(x, y, config.randomOffset)
    }

    private suspend fun clickTextStep(
        label: String,
        keyword: String,
        limitArea: String,
        delaySec: Double,
        config: BotConfig
    ): Boolean {
        val bmp = screenProvider() ?: return false
        val match = ocr.findTextInRegion(bmp, keyword, limitArea)
        if (match != null) {
            statusCallback("$label (OCR:${match.matchedText})", loopCount)
            tapPoint(match.x, match.y, config)
            if (delaySec > 0) waitSec(delaySec, config)
            return true
        }
        return false
    }

    private suspend fun clickImageStep(
        label: String,
        condFile: String,
        clickFile: String,
        condLimit: String,
        clickLimit: String? = null,
        condThresh: Double,
        clickThresh: Double,
        delaySec: Double,
        config: BotConfig
    ): Boolean {
        val bmp = screenProvider() ?: return false
        val effCondThresh = min(condThresh, config.threshold)
        val effClickThresh = min(clickThresh, config.threshold)
        val mCond = matcher.findTemplate(bmp, condFile, 1440, condLimit, effCondThresh)
        if (mCond != null) {
            val mClick = matcher.findTemplate(bmp, clickFile, 1440, clickLimit ?: condLimit, effClickThresh) ?: mCond
            statusCallback(label, loopCount)
            tapPoint(mClick.x, mClick.y, config)
            if (delaySec > 0) waitSec(delaySec, config)
            return true
        }
        return false
    }

    private suspend fun runStep21ExitHeal(config: BotConfig) {
        clickImageStep(
            "21 退出治疗",
            "step21_退出治疗_cond.png",
            "step21_退出治疗_click.png",
            "86.9% 9.1% 96.5% 13.5%", null, 0.85, 0.85, 0.5, config
        )
    }

    private suspend fun runSingleCycle(config: BotConfig) {
        val initialBmp = screenProvider()
        val W = initialBmp?.width ?: 1440
        val H = initialBmp?.height ?: 2560

        // Step 01: 点击放大镜 (7.2%, 52.7%) delay 0.5s
        statusCallback("01 点击放大镜", loopCount)
        tapPercent(7.2, 52.7, W, H, config)
        waitSec(0.5, config)

        // Step 02: 点击高级感染体
        clickImageStep(
            "02 点击高级感染体",
            "step02_点击高级感染体_cond.jpg",
            "step02_点击高级感染体_click.jpg",
            "1% 52.1% 100% 65.9%", null, 0.75, 0.85, 0.5, config
        )

        // Step 03: 点击文字 "搜索"
        clickTextStep("03 搜索感染体", "搜索", "61.9% 89.9% 98.5% 99.3%", 0.5, config)

        // Step 04: 识图条件 + 点击文字 "集结" (delay 2.0s)
        val bmp4 = screenProvider()
        if (bmp4 != null && matcher.findTemplate(bmp4, "step04_集结感染体_cond.png", 1440, "13.3% 27.5% 86.7% 44.6%", config.threshold) != null) {
            clickTextStep("04 集结感染体", "集结", "34% 30.8% 66.5% 40.1%", 2.0, config)
        }

        // Step 05: 点击文字 "发起集结"
        clickTextStep("05 发起集结", "发起集结", "28% 62.3% 70.1% 72.1%", 0.5, config)

        // Step 06: 判定队列 (队列上限非6时启用，满队列则关闭并跳回 Step 01)
        if (!config.queueMax6) {
            val qFull = clickImageStep(
                "06 队列已满返回",
                "step06_判定队列_cond.png",
                "step06_判定队列_click.png",
                "80.9% 27.5% 97.8% 38.3%", null, 0.75, 0.85, 1.0, config
            )
            if (qFull) return
        }

        // Step 07 & Step 08 循环重试逻辑（原脚本 Step 08 条件失败时最多跳回 Step 07 重试 10 次）
        var launched = false
        var retryCount = 0
        while (retryCount < 10 && isRunning) {
            if (config.saveStamina) {
                val picked = clickImageStep(
                    "07 选择凯莉队伍",
                    "step07_选择凯莉队伍_cond.png",
                    "step07_选择凯莉队伍_click.png",
                    "0.5% 79.9% 99.9% 84.9%",
                    "0.6% 79.4% 99.7% 86.5%",
                    0.85, 0.80, 0.5, config
                )
                if (!picked) return // Step 07 失败直接跳回 Step 01
            }

            // Step 08: 校验凯莉头像 + OCR 点击 "出征"
            val bmp8 = screenProvider() ?: return
            val hasKaili = if (config.saveStamina) {
                matcher.findTemplate(bmp8, "step08_出征_cond.jpg", 1440, "4% 13.6% 95.8% 39.8%", config.threshold) != null
            } else true

            if (hasKaili) {
                val ok = clickTextStep("08 出征", "出征", "36.7% 91.3% 64% 97.6%", 0.5, config)
                if (ok) {
                    launched = true
                    break
                } else if (!config.saveStamina) {
                    return
                }
            }
            retryCount++
            waitSec(0.4, config)
        }
        if (!launched) return

        // Step 09 & 10: 判定撞车 & 返回重启（原脚本 Step 10 成功后跳至 Step 21）
        clickImageStep(
            "09 判定撞车",
            "step09_判定撞车_cond.png",
            "step09_判定撞车_click.png",
            "9.3% 52.9% 52.2% 68.2%", null, 0.85, 0.85, 0.5, config
        )
        if (clickImageStep(
                "10 返回重启",
                "step10_返回重启_cond.png",
                "step10_返回重启_click.png",
                "0% 90.8% 20% 99.9%", null, 0.85, 0.85, 0.5, config
            )
        ) {
            runStep21ExitHeal(config)
            return
        }

        // Step 11: 使用鸡腿 (检测颜色 #5691cb 相似度72 + 点击图片，失败则跳回 Step 01)
        val bmp11 = screenProvider() ?: return
        val hasColor = matcher.checkColorInRegion(bmp11, "64.8% 33.9% 93.2% 45.6%", "#5691cb", 72)
        val click11 = matcher.findTemplate(bmp11, "step11_使用鸡腿_click.png", 1440, "64.8% 33.9% 93.2% 45.6%", config.threshold)
        if (hasColor && click11 != null) {
            statusCallback("11 使用鸡腿", loopCount)
            tapPoint(click11.x, click11.y, config)
            waitSec(0.5, config)
        } else {
            return
        }

        // Step 12: 补满鸡腿
        clickImageStep(
            "12 补满鸡腿",
            "step12_补满鸡腿_cond.png",
            "step12_补满鸡腿_click.png",
            "44.6% 32.2% 68.4% 47.6%",
            "28.1% 18.2% 95.3% 55.2%",
            0.60, 0.85, 0.5, config
        )

        // Step 13: 退出界面
        clickImageStep(
            "13 退出界面",
            "step13_退出界面_cond.png",
            "step13_退出界面_click.png",
            "84.4% 4.1% 99.6% 15%", null, 0.85, 0.85, 0.5, config
        )

        // Step 14: 补体力后再次出征 (头像校验 + OCR "出征")
        val bmp14 = screenProvider() ?: return
        val hasKaili14 = if (config.saveStamina) {
            matcher.findTemplate(bmp14, "step14_出征_cond.jpg", 1440, "4% 13.6% 95.8% 39.8%", config.threshold) != null
        } else true
        if (hasKaili14) {
            clickTextStep("14 再次出征", "出征", "36.7% 91.3% 64% 97.6%", 0.5, config)
        }

        // Step 15 & 16: 判定撞车 & 返回重启
        clickImageStep(
            "15 判定撞车",
            "step15_判定撞车_cond.png",
            "step15_判定撞车_click.png",
            "9.3% 52.9% 52.2% 68.2%", null, 0.85, 0.85, 0.5, config
        )
        if (clickImageStep(
                "16 返回重启",
                "step16_返回重启_cond.png",
                "step16_返回重启_click.png",
                "0% 90.8% 20% 99.9%", null, 0.85, 0.85, 1.0, config
            )
        ) {
            return
        }

        // Step 17: 治疗（点击图片）
        clickImageStep(
            "17 点击治疗",
            "step17_治疗_cond.png",
            "step17_治疗_click.png",
            "71.3% 52.7% 99.7% 85.6%",
            "70.5% 54.4% 100% 90.2%",
            0.77, 0.85, 0.5, config
        )

        // Step 18: 免费治疗（识图后点中心或 50.2%, 79.6%）
        val bmp18 = screenProvider()
        if (bmp18 != null) {
            val m18 = matcher.findTemplate(bmp18, "step18_免费治疗_cond.png", 1440, "25.3% 72.4% 74.9% 85.2%", config.threshold)
            if (m18 != null) {
                statusCallback("18 免费治疗", loopCount)
                tapPoint(m18.x, m18.y, config)
                waitSec(0.5, config)
            }
        }

        // Step 19: 超额度治疗 (OCR 点击 "治疗")
        clickTextStep("19 超额度治疗", "治疗", "46.7% 58.6% 100% 100%", 1.0, config)

        // Step 20: 军团互助 (OCR 点击 "军团互助")
        clickTextStep("20 军团互助", "军团互助", "43.1% 66.1% 99.7% 94.5%", 1.0, config)

        // Step 21: 退出治疗
        runStep21ExitHeal(config)
    }
}
