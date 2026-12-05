package com.yu.kaili.helper

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

data class BotConfig(
    val queueMax6: Boolean = false,
    val fullQueue: Boolean = false,     // false = 默认省体力选凯莉；true = 全队列模式
    val eatDrumstick: Boolean = true,   // true = 开启啃鸡腿；false = 禁用步骤11-16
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
            delay(1000)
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

    /** 严格模拟自动精灵的“执行前等待” */
    private suspend fun waitBeforeStep(seconds: Double, config: BotConfig) {
        if (seconds <= 0.0) return
        val baseMs = (seconds * 1000).toLong()
        val extra = if (config.randomOffset) Random.nextLong(30L, 120L) else 0L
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
        preDelaySec: Double,
        label: String,
        keyword: String,
        limitArea: String,
        config: BotConfig
    ): Boolean {
        waitBeforeStep(preDelaySec, config)
        val bmp = screenProvider() ?: return false
        val match = ocr.findTextInRegion(bmp, keyword, limitArea)
        if (match != null) {
            statusCallback("$label (OCR:${match.matchedText})", loopCount)
            tapPoint(match.x, match.y, config)
            return true
        }
        return false
    }

    private suspend fun clickImageStep(
        preDelaySec: Double,
        label: String,
        condFile: String,
        clickFile: String,
        condLimit: String,
        clickLimit: String? = null,
        condThresh: Double,
        clickThresh: Double,
        config: BotConfig
    ): Boolean {
        waitBeforeStep(preDelaySec, config)
        val bmp = screenProvider() ?: return false
        val effCondThresh = min(condThresh, config.threshold)
        val effClickThresh = min(clickThresh, config.threshold)
        val mCond = matcher.findTemplate(bmp, condFile, 1440, condLimit, effCondThresh)
        if (mCond != null) {
            val mClick = matcher.findTemplate(bmp, clickFile, 1440, clickLimit ?: condLimit, effClickThresh) ?: mCond
            statusCallback(label, loopCount)
            tapPoint(mClick.x, mClick.y, config)
            return true
        }
        return false
    }

    private suspend fun runSingleCycle(config: BotConfig) {
        // 每次重新开始第 1 步时，步骤 08 的 10 次重试计数器都会自动重置为 0
        var step8RetryCount = 0

        // Step 01: 点击放大镜 (前等 0.5s)
        waitBeforeStep(0.5, config)
        val bmp1 = screenProvider()
        val W = bmp1?.width ?: 1440
        val H = bmp1?.height ?: 2560
        statusCallback("01 点击放大镜", loopCount)
        tapPercent(7.2, 52.7, W, H, config)

        // Step 02: 点击高级感染体 (前等 0.5s)
        clickImageStep(
            0.5, "02 点击高级感染体",
            "step02_点击高级感染体_cond.jpg",
            "step02_点击高级感染体_click.jpg",
            "1% 52.1% 100% 65.9%", null, 0.75, 0.85, config
        )

        // Step 03: 搜索感染体 (前等 0.5s，OCR 点击 "搜索")
        clickTextStep(0.5, "03 搜索感染体", "搜索", "61.9% 89.9% 98.5% 99.3%", config)

        // Step 04: 集结感染体 (严格先等 2.0s 等镜头移动到感染体，再校验图 + OCR 点击 "集结")
        waitBeforeStep(2.0, config)
        val bmp4 = screenProvider()
        if (bmp4 != null && matcher.findTemplate(bmp4, "step04_集结感染体_cond.png", 1440, "13.3% 27.5% 86.7% 44.6%", config.threshold) != null) {
            val match4 = ocr.findTextInRegion(bmp4, "集结", "34% 30.8% 66.5% 40.1%")
            if (match4 != null) {
                statusCallback("04 集结感染体 (OCR:${match4.matchedText})", loopCount)
                tapPoint(match4.x, match4.y, config)
            }
        }

        // Step 05: 发起集结 (前等 0.5s，OCR 点击 "发起集结")
        clickTextStep(0.5, "05 发起集结", "发起集结", "28% 62.3% 70.1% 72.1%", config)

        // Step 06: 判定队列 (队列上限非6时启用；成功后等 0.5s 跳回 Step 01)
        if (!config.queueMax6) {
            val qFull = clickImageStep(
                1.0, "06 队列已满返回",
                "step06_判定队列_cond.png",
                "step06_判定队列_click.png",
                "80.9% 27.5% 97.8% 38.3%", null, 0.75, 0.85, config
            )
            if (qFull) {
                waitBeforeStep(0.5, config)
                return
            }
        }

        // Step 07 & Step 08：区分【默认省体力模式】与【全队列模式】
        if (!config.fullQueue) {
            // 【默认省体力模式】：启用步骤 07 + 启用步骤 08 凯莉头像条件 + 条件失败跳回 07（限 10 次）
            while (isRunning) {
                val picked = clickImageStep(
                    0.5, "07 选择凯莉队伍",
                    "step07_选择凯莉队伍_cond.png",
                    "step07_选择凯莉队伍_click.png",
                    "0.5% 79.9% 99.9% 84.9%",
                    "0.6% 79.4% 99.7% 86.5%",
                    0.85, 0.80, config
                )
                if (!picked) {
                    // Step 07 执行失败 -> 直接跳回 Step 01
                    return
                }

                // Step 08：前等 0.5s，检查凯莉头像条件
                waitBeforeStep(0.5, config)
                val bmp8 = screenProvider() ?: return
                val hasKaili = matcher.findTemplate(bmp8, "step08_出征_cond.jpg", 1440, "4% 13.6% 95.8% 39.8%", config.threshold) != null

                if (hasKaili) {
                    val m8 = ocr.findTextInRegion(bmp8, "出征", "36.7% 91.3% 64% 97.6%")
                    if (m8 != null) {
                        statusCallback("08 出征 (OCR:${m8.matchedText})", loopCount)
                        tapPoint(m8.x, m8.y, config)
                    }
                    break
                } else {
                    step8RetryCount++
                    if (step8RetryCount <= 10) {
                        statusCallback("08 非凯莉头像，回07重选 ($step8RetryCount/10)", loopCount)
                        continue // 跳回 Step 07
                    } else {
                        statusCallback("08 重选满10次，进入返回重启", loopCount)
                        break // 满10次后流转至 Step 09 & Step 10 返回重启并回到 Step 01
                    }
                }
            }
        } else {
            // 【全队列模式】：禁用步骤 07、禁用步骤 08 条件与回 07、启用步骤 08 执行失败跳回 Step 01
            val ok8 = clickTextStep(0.5, "08 全队列出征", "出征", "36.7% 91.3% 64% 97.6%", config)
            if (!ok8) {
                statusCallback("08 未找到出征，跳回 01", loopCount)
                return
            }
        }

        // Step 09: 判定撞车 (前等 0.5s)
        clickImageStep(
            0.5, "09 判定撞车",
            "step09_判定撞车_cond.png",
            "step09_判定撞车_click.png",
            "9.3% 52.9% 52.2% 68.2%", null, 0.85, 0.85, config
        )

        // Step 10: 返回重启 (前等 0.5s；执行成功后直接回到 Step 01，并自动重置步骤 08 的 10 次计数)
        if (clickImageStep(
                0.5, "10 返回重启",
                "step10_返回重启_cond.png",
                "step10_返回重启_click.png",
                "0% 90.8% 20% 99.9%", null, 0.85, 0.85, config
            )
        ) {
            waitBeforeStep(0.5, config)
            return
        }

        // Step 11 ~ 16：由“啃鸡腿”开关控制（关闭时完全跳过 11-16，直接进入步骤 17 治疗）
        if (config.eatDrumstick) {
            // Step 11: 使用鸡腿 (前等 0.5s，检测颜色 #5691cb + 点击图片；失败直接跳回 Step 01)
            waitBeforeStep(0.5, config)
            val bmp11 = screenProvider() ?: return
            val hasColor = matcher.checkColorInRegion(bmp11, "64.8% 33.9% 93.2% 45.6%", "#5691cb", 72)
            val click11 = if (hasColor) {
                matcher.findTemplate(bmp11, "step11_使用鸡腿_click.png", 1440, "64.8% 33.9% 93.2% 45.6%", config.threshold)
            } else null

            if (click11 != null) {
                statusCallback("11 使用鸡腿", loopCount)
                tapPoint(click11.x, click11.y, config)
            } else {
                // Step 11 失败（未弹缺体力）-> 跳回 Step 01
                return
            }

            // Step 12: 补满鸡腿 (前等 0.5s)
            clickImageStep(
                0.5, "12 补满鸡腿",
                "step12_补满鸡腿_cond.png",
                "step12_补满鸡腿_click.png",
                "44.6% 32.2% 68.4% 47.6%",
                "28.1% 18.2% 95.3% 55.2%",
                0.60, 0.85, config
            )

            // Step 13: 退出界面 (前等 0.5s)
            clickImageStep(
                0.5, "13 退出界面",
                "step13_退出界面_cond.png",
                "step13_退出界面_click.png",
                "84.4% 4.1% 99.6% 15%", null, 0.85, 0.85, config
            )

            // Step 14: 补完体力后再次出征 (前等 0.5s)
            if (!config.fullQueue) {
                // 默认省体力模式：校验凯莉头像后点击出征
                waitBeforeStep(0.5, config)
                val bmp14 = screenProvider() ?: return
                val hasKaili14 = matcher.findTemplate(bmp14, "step14_出征_cond.jpg", 1440, "4% 13.6% 95.8% 39.8%", config.threshold) != null
                if (hasKaili14) {
                    val m14 = ocr.findTextInRegion(bmp14, "出征", "36.7% 91.3% 64% 97.6%")
                    if (m14 != null) {
                        statusCallback("14 再次出征 (OCR:${m14.matchedText})", loopCount)
                        tapPoint(m14.x, m14.y, config)
                    }
                }
            } else {
                // 全队列模式：禁用头像条件，启用执行失败跳回 Step 01
                val ok14 = clickTextStep(0.5, "14 全队列再出征", "出征", "36.7% 91.3% 64% 97.6%", config)
                if (!ok14) {
                    statusCallback("14 未找到出征，跳回 01", loopCount)
                    return
                }
            }

            // Step 15: 判定撞车 (前等 0.5s)
            clickImageStep(
                0.5, "15 判定撞车",
                "step15_判定撞车_cond.png",
                "step15_判定撞车_click.png",
                "9.3% 52.9% 52.2% 68.2%", null, 0.85, 0.85, config
            )

            // Step 16: 返回重启 (前等 0.5s；成功后等 1.0s 跳回 Step 01)
            if (clickImageStep(
                    0.5, "16 返回重启",
                    "step16_返回重启_cond.png",
                    "step16_返回重启_click.png",
                    "0% 90.8% 20% 99.9%", null, 0.85, 0.85, config
                )
            ) {
                waitBeforeStep(1.0, config)
                return
            }
        }

        // Step 17: 治疗 (前等 0.5s)
        clickImageStep(
            0.5, "17 点击治疗",
            "step17_治疗_cond.png",
            "step17_治疗_click.png",
            "71.3% 52.7% 99.7% 85.6%",
            "70.5% 54.4% 100% 90.2%",
            0.77, 0.85, config
        )

        // Step 18: 免费治疗 (前等 0.5s)
        waitBeforeStep(0.5, config)
        val bmp18 = screenProvider()
        if (bmp18 != null) {
            val m18 = matcher.findTemplate(bmp18, "step18_免费治疗_cond.png", 1440, "25.3% 72.4% 74.9% 85.2%", config.threshold)
            if (m18 != null) {
                statusCallback("18 免费治疗", loopCount)
                tapPoint(m18.x, m18.y, config)
            }
        }

        // Step 19: 超额度治疗 (前等 1.0s，OCR 点击 "治疗")
        clickTextStep(1.0, "19 超额度治疗", "治疗", "46.7% 58.6% 100% 100%", config)

        // Step 20: 军团互助 (前等 1.0s，OCR 点击 "军团互助")
        clickTextStep(1.0, "20 军团互助", "军团互助", "43.1% 66.1% 99.7% 94.5%", config)

        // Step 21: 退出治疗 (前等 0.5s)
        clickImageStep(
            0.5, "21 退出治疗",
            "step21_退出治疗_cond.png",
            "step21_退出治疗_click.png",
            "86.9% 9.1% 96.5% 13.5%", null, 0.85, 0.85, config
        )
    }
}
