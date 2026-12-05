package com.yu.kaili.helper

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

data class BotConfig(
    val queueMax6: Boolean = false,
    val fullQueue: Boolean = false,
    val eatDrumstick: Boolean = true,
    val randomOffset: Boolean = true
)

class KailiScriptEngine(
    private val context: Context,
    private val screenProvider: () -> Bitmap?,
    private val configProvider: () -> BotConfig,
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

    fun start() {
        if (isRunning) return
        isRunning = true
        job = scope.launch {
            statusCallback("准备启动...", loopCount)
            delay(1000)
            while (isActive && isRunning) {
                try {
                    runSingleCycle(configProvider())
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

    /** 三重兜底识别出征按钮：1) 关键词“出征/出” -> 2) 蓝按钮内倒计时“00:” -> 3) 右侧“到达”文字 */
    private suspend fun findAndClickMarchButton(bmp: Bitmap, sc: StepConfig, config: BotConfig): TextMatch? {
        val roi = sc.roi.ifBlank { "28% 90% 72% 100%" }
        val kw = sc.keyword.ifBlank { "出征" }

        // 1. 主关键词 + 单字“出”兜底
        var m = ocr.findTextInRegion(bmp, kw, roi)
        if (m == null && kw != "出") {
            m = ocr.findTextInRegion(bmp, "出", roi)
        }
        if (m != null) {
            tapPoint(m.x, m.y, config)
            return m
        }

        // 2. 按钮上方行军时间 “00:” 兜底
        val mTimer = ocr.findTextInRegion(bmp, "00:", "28% 90% 72% 98%")
        if (mTimer != null) {
            val tx = (0.505 * bmp.width).roundToInt()
            val ty = (0.958 * bmp.height).roundToInt()
            tapPoint(tx, ty, config)
            return TextMatch(tx, ty, "倒计时兜底(${mTimer.matchedText})")
        }

        // 3. 右侧“到达”标签兜底
        val mArrive = ocr.findTextInRegion(bmp, "到达", "70% 90% 100% 100%")
        if (mArrive != null) {
            val tx = (0.505 * bmp.width).roundToInt()
            val ty = (0.958 * bmp.height).roundToInt()
            tapPoint(tx, ty, config)
            return TextMatch(tx, ty, "到达兜底")
        }

        return null
    }

    /** 悬浮窗单步实时测试：完全同步当前全局开关（全队列 / 队列上限6 / 啃鸡腿） */
    fun testSingleStep(stepNum: Int) {
        scope.launch {
            val config = configProvider()
            val sc = StepConfigManager.get(context, stepNum)
            val bmp = screenProvider()
            if (bmp == null) {
                statusCallback("测试失败: 未获取到画面", loopCount)
                return@launch
            }
            val msg = when (stepNum) {
                1 -> {
                    val parts = sc.keyword.split(",")
                    val px = parts.getOrNull(0)?.replace("%", "")?.trim()?.toDoubleOrNull() ?: 7.2
                    val py = parts.getOrNull(1)?.replace("%", "")?.trim()?.toDoubleOrNull() ?: 52.7
                    tapPercent(px, py, bmp.width, bmp.height, config)
                    "测01: 已点击 ($px%, $py%)"
                }
                2 -> testImgPair(bmp, "step02_点击高级感染体_cond.jpg", "step02_点击高级感染体_click.jpg", sc, config)
                3 -> testOcrOnly(bmp, sc, config)
                4 -> {
                    val mImg = matcher.findTemplateDetailed(bmp, "step04_集结感染体_cond.png", 1440, "13.3% 27.5% 86.7% 44.6%", sc.threshold)
                    val mTxt = ocr.findTextInRegion(bmp, sc.keyword.ifBlank { "集结" }, sc.roi)
                    val sStr = String.format(Locale.US, "%.2f", mImg?.score ?: 0.0)
                    if (mImg != null && mImg.matched && mTxt != null) {
                        tapPoint(mTxt.x, mTxt.y, config)
                        "测04命中: 图=$sStr OCR=${mTxt.matchedText}"
                    } else {
                        "测04未中: 图=$sStr(阈${sc.threshold}) OCR=${mTxt?.matchedText ?: "无"}"
                    }
                }
                5 -> testOcrOnly(bmp, sc, config)
                6 -> {
                    val prefix = if (config.queueMax6) "[6队列跳过] " else ""
                    val mTitle = ocr.findTextInRegion(bmp, sc.keyword.ifBlank { "行军队列" }, "20% 24% 80% 42%")
                    val mImg = matcher.findTemplateDetailed(bmp, "step06_判定队列_cond.png", 1440, sc.roi, sc.threshold)
                    val sStr = String.format(Locale.US, "%.2f", mImg?.score ?: 0.0)
                    if (mTitle != null && mImg != null && mImg.matched) {
                        tapPoint(mImg.x, mImg.y, config)
                        "${prefix}测06命中满队列! 图=$sStr"
                    } else {
                        "${prefix}测06未触发(正常): 图=$sStr 弹窗=${mTitle?.matchedText ?: "无"}"
                    }
                }
                7 -> {
                    val prefix = if (config.fullQueue) "[全队列跳过] " else ""
                    prefix + testImgPair(bmp, "step07_选择凯莉队伍_cond.png", "step07_选择凯莉队伍_click.png", sc, config)
                }
                8 -> testMarchStep(bmp, 8, "step08_出征_cond.jpg", sc, config)
                9 -> testImgPair(bmp, "step09_判定撞车_cond.png", "step09_判定撞车_click.png", sc, config)
                10 -> testImgPair(bmp, "step10_返回重启_cond.png", "step10_返回重启_click.png", sc, config)
                11 -> {
                    val prefix = if (!config.eatDrumstick) "[啃鸡腿已关] " else ""
                    val hasC = matcher.checkColorInRegion(bmp, sc.roi, sc.keyword.ifBlank { "#5691cb" }, 72)
                    val mImg = matcher.findTemplateDetailed(bmp, "step11_使用鸡腿_click.png", 1440, sc.roi, sc.threshold)
                    val sStr = String.format(Locale.US, "%.2f", mImg?.score ?: 0.0)
                    if (hasC && mImg != null && mImg.matched) {
                        tapPoint(mImg.x, mImg.y, config)
                        "${prefix}测11命中鸡腿: 色=OK 图=$sStr"
                    } else {
                        "${prefix}测11未中: 色=$hasC 图=$sStr"
                    }
                }
                12 -> {
                    val prefix = if (!config.eatDrumstick) "[啃鸡腿已关] " else ""
                    prefix + testImgPair(bmp, "step12_补满鸡腿_cond.png", "step12_补满鸡腿_click.png", sc, config)
                }
                13 -> {
                    val prefix = if (!config.eatDrumstick) "[啃鸡腿已关] " else ""
                    prefix + testImgPair(bmp, "step13_退出界面_cond.png", "step13_退出界面_click.png", sc, config)
                }
                14 -> {
                    val prefix = if (!config.eatDrumstick) "[啃鸡腿已关] " else ""
                    prefix + testMarchStep(bmp, 14, "step14_出征_cond.jpg", sc, config)
                }
                15 -> {
                    val prefix = if (!config.eatDrumstick) "[啃鸡腿已关] " else ""
                    prefix + testImgPair(bmp, "step15_判定撞车_cond.png", "step15_判定撞车_click.png", sc, config)
                }
                16 -> {
                    val prefix = if (!config.eatDrumstick) "[啃鸡腿已关] " else ""
                    prefix + testImgPair(bmp, "step16_返回重启_cond.png", "step16_返回重启_click.png", sc, config)
                }
                17 -> testImgPair(bmp, "step17_治疗_cond.png", "step17_治疗_click.png", sc, config)
                18 -> {
                    val mImg = matcher.findTemplateDetailed(bmp, "step18_免费治疗_cond.png", 1440, sc.roi, sc.threshold)
                    val sStr = String.format(Locale.US, "%.2f", mImg?.score ?: 0.0)
                    if (mImg != null && mImg.matched) {
                        tapPoint(mImg.x, mImg.y, config)
                        "测18命中: 图=$sStr"
                    } else "测18未中: 图=$sStr(阈${sc.threshold})"
                }
                19, 20 -> testOcrOnly(bmp, sc, config)
                21 -> testImgPair(bmp, "step21_退出治疗_cond.png", "step21_退出治疗_click.png", sc, config)
                else -> "未知步骤 $stepNum"
            }
            statusCallback(msg, loopCount)
        }
    }

    private suspend fun testMarchStep(
        bmp: Bitmap,
        stepNum: Int,
        avatarFile: String,
        sc: StepConfig,
        config: BotConfig
    ): String {
        val tag = String.format(Locale.US, "%02d", stepNum)
        return if (config.fullQueue) {
            // 全队列模式：跳过凯莉头像校验，直接识别出征按钮
            val m = findAndClickMarchButton(bmp, sc, config)
            if (m != null) {
                "测${tag}(全队列)命中: ${m.matchedText}"
            } else {
                "测${tag}(全队列)未中: 未识别到出征"
            }
        } else {
            // 省体力模式：先校验凯莉头像，再识别出征按钮
            val mImg = matcher.findTemplateDetailed(bmp, avatarFile, 1440, "4% 13.6% 95.8% 39.8%", sc.threshold)
            val sStr = String.format(Locale.US, "%.2f", mImg?.score ?: 0.0)
            if (mImg != null && mImg.matched) {
                val m = findAndClickMarchButton(bmp, sc, config)
                if (m != null) {
                    "测${tag}(省体力)命中: 头像=$sStr ${m.matchedText}"
                } else {
                    "测${tag}(省体力)未中: 头像=$sStr 出征=无"
                }
            } else {
                "测${tag}(省体力)未中: 头像=$sStr(阈${sc.threshold})"
            }
        }
    }

    private fun testImgPair(bmp: Bitmap, condF: String, clickF: String, sc: StepConfig, cfg: BotConfig): String {
        val m = matcher.findTemplateDetailed(bmp, condF, 1440, sc.roi, sc.threshold)
        val sStr = String.format(Locale.US, "%.2f", m?.score ?: 0.0)
        return if (m != null && m.matched) {
            val mClick = matcher.findTemplate(bmp, clickF, 1440, sc.roi, sc.threshold) ?: m
            tapPoint(mClick.x, mClick.y, cfg)
            "测${sc.stepNum}命中: 分=$sStr"
        } else {
            "测${sc.stepNum}未中: 分=$sStr(阈${sc.threshold})"
        }
    }

    private suspend fun testOcrOnly(bmp: Bitmap, sc: StepConfig, cfg: BotConfig): String {
        val m = ocr.findTextInRegion(bmp, sc.keyword, sc.roi)
        return if (m != null) {
            tapPoint(m.x, m.y, cfg)
            "测${sc.stepNum}命中: ${m.matchedText}"
        } else {
            "测${sc.stepNum}未识别到[${sc.keyword}]"
        }
    }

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

    private suspend fun clickTextStep(sc: StepConfig, config: BotConfig): Boolean {
        if (!sc.enabled) return false
        waitBeforeStep(sc.preDelaySec, config)
        val bmp = screenProvider() ?: return false
        val match = ocr.findTextInRegion(bmp, sc.keyword, sc.roi)
        if (match != null) {
            statusCallback("${sc.name} (${match.matchedText})", loopCount)
            tapPoint(match.x, match.y, config)
            return true
        }
        return false
    }

    private suspend fun clickImageStep(
        sc: StepConfig,
        condFile: String,
        clickFile: String,
        clickRoiOverride: String? = null,
        config: BotConfig
    ): Boolean {
        if (!sc.enabled) return false
        waitBeforeStep(sc.preDelaySec, config)
        val bmp = screenProvider() ?: return false
        val mCond = matcher.findTemplate(bmp, condFile, 1440, sc.roi, sc.threshold)
        if (mCond != null) {
            val mClick = matcher.findTemplate(bmp, clickFile, 1440, clickRoiOverride ?: sc.roi, sc.threshold) ?: mCond
            statusCallback(sc.name, loopCount)
            tapPoint(mClick.x, mClick.y, config)
            return true
        }
        return false
    }

    private suspend fun runSingleCycle(config: BotConfig) {
        var step8RetryCount = 0

        // Step 01
        val s1 = StepConfigManager.get(context, 1)
        if (s1.enabled) {
            waitBeforeStep(s1.preDelaySec, config)
            val bmp1 = screenProvider()
            val W = bmp1?.width ?: 1440
            val H = bmp1?.height ?: 2560
            val parts = s1.keyword.split(",")
            val px = parts.getOrNull(0)?.replace("%", "")?.trim()?.toDoubleOrNull() ?: 7.2
            val py = parts.getOrNull(1)?.replace("%", "")?.trim()?.toDoubleOrNull() ?: 52.7
            statusCallback(s1.name, loopCount)
            tapPercent(px, py, W, H, config)
        }

        // Step 02
        clickImageStep(StepConfigManager.get(context, 2), "step02_点击高级感染体_cond.jpg", "step02_点击高级感染体_click.jpg", null, config)

        // Step 03
        clickTextStep(StepConfigManager.get(context, 3), config)

        // Step 04 (严格先等 2.0s)
        val s4 = StepConfigManager.get(context, 4)
        if (s4.enabled) {
            waitBeforeStep(s4.preDelaySec, config)
            val bmp4 = screenProvider()
            if (bmp4 != null && matcher.findTemplate(bmp4, "step04_集结感染体_cond.png", 1440, "13.3% 27.5% 86.7% 44.6%", s4.threshold) != null) {
                val match4 = ocr.findTextInRegion(bmp4, s4.keyword.ifBlank { "集结" }, s4.roi)
                if (match4 != null) {
                    statusCallback("${s4.name} (${match4.matchedText})", loopCount)
                    tapPoint(match4.x, match4.y, config)
                }
            }
        }

        // Step 05
        clickTextStep(StepConfigManager.get(context, 5), config)

        // Step 06: 判定队列 (双重防误触：必须识别到“行军队列”弹窗文字 + ZNCC 匹配关闭叉号)
        val s6 = StepConfigManager.get(context, 6)
        if (!config.queueMax6 && s6.enabled) {
            waitBeforeStep(s6.preDelaySec, config)
            val bmp6 = screenProvider()
            if (bmp6 != null) {
                val hasQueueTitle = ocr.findTextInRegion(bmp6, s6.keyword.ifBlank { "行军队列" }, "20% 24% 80% 42%") != null
                val mClose = if (hasQueueTitle) {
                    matcher.findTemplate(bmp6, "step06_判定队列_cond.png", 1440, s6.roi, s6.threshold)
                } else null

                if (hasQueueTitle && mClose != null) {
                    val mClick = matcher.findTemplate(bmp6, "step06_判定队列_click.png", 1440, s6.roi, s6.threshold) ?: mClose
                    statusCallback("06 确认满队列，关闭返回", loopCount)
                    tapPoint(mClick.x, mClick.y, config)
                    waitBeforeStep(1.0, config)
                    return
                }
            }
        }

        // Step 07 & Step 08
        val s7 = StepConfigManager.get(context, 7)
        val s8 = StepConfigManager.get(context, 8)
        if (!config.fullQueue) {
            while (isRunning) {
                val picked = clickImageStep(s7, "step07_选择凯莉队伍_cond.png", "step07_选择凯莉队伍_click.png", "0.6% 79.4% 99.7% 86.5%", config)
                if (!picked) return

                if (s8.enabled) {
                    waitBeforeStep(s8.preDelaySec, config)
                    val bmp8 = screenProvider() ?: return
                    val hasKaili = matcher.findTemplate(bmp8, "step08_出征_cond.jpg", 1440, "4% 13.6% 95.8% 39.8%", s8.threshold) != null
                    if (hasKaili) {
                        val m8 = findAndClickMarchButton(bmp8, s8, config)
                        if (m8 != null) {
                            statusCallback("08 出征 (${m8.matchedText})", loopCount)
                        } else {
                            statusCallback("08 头像命中但未识别到出征", loopCount)
                        }
                        break
                    } else {
                        step8RetryCount++
                        if (step8RetryCount <= 10) {
                            statusCallback("08 非凯莉，回07重选 ($step8RetryCount/10)", loopCount)
                            continue
                        } else {
                            statusCallback("08 满10次，进入返回重启", loopCount)
                            break
                        }
                    }
                } else break
            }
        } else {
            if (s8.enabled) {
                waitBeforeStep(s8.preDelaySec, config)
                var clicked8: TextMatch? = null
                for (attempt in 1..3) {
                    val bmp8 = screenProvider() ?: break
                    clicked8 = findAndClickMarchButton(bmp8, s8, config)
                    if (clicked8 != null) break
                    if (attempt < 3) delay(400)
                }
                if (clicked8 != null) {
                    statusCallback("08 全队列出征 (${clicked8.matchedText})", loopCount)
                } else {
                    statusCallback("08 未找到出征，回01重启", loopCount)
                    return
                }
            }
        }

        // Step 09 & Step 10
        clickImageStep(StepConfigManager.get(context, 9), "step09_判定撞车_cond.png", "step09_判定撞车_click.png", null, config)
        if (clickImageStep(StepConfigManager.get(context, 10), "step10_返回重启_cond.png", "step10_返回重启_click.png", null, config)) {
            waitBeforeStep(0.5, config)
            return
        }

        // Step 11 ~ 16 (受“啃鸡腿”开关控制)
        if (config.eatDrumstick) {
            val s11 = StepConfigManager.get(context, 11)
            if (s11.enabled) {
                waitBeforeStep(s11.preDelaySec, config)
                val bmp11 = screenProvider() ?: return
                val hasColor = matcher.checkColorInRegion(bmp11, s11.roi, s11.keyword.ifBlank { "#5691cb" }, 72)
                val click11 = if (hasColor) matcher.findTemplate(bmp11, "step11_使用鸡腿_click.png", 1440, s11.roi, s11.threshold) else null
                if (click11 != null) {
                    statusCallback(s11.name, loopCount)
                    tapPoint(click11.x, click11.y, config)
                } else {
                    return
                }
            }

            clickImageStep(StepConfigManager.get(context, 12), "step12_补满鸡腿_cond.png", "step12_补满鸡腿_click.png", "28.1% 18.2% 95.3% 55.2%", config)
            clickImageStep(StepConfigManager.get(context, 13), "step13_退出界面_cond.png", "step13_退出界面_click.png", null, config)

            val s14 = StepConfigManager.get(context, 14)
            if (s14.enabled) {
                waitBeforeStep(s14.preDelaySec, config)
                if (!config.fullQueue) {
                    val bmp14 = screenProvider() ?: return
                    val hasKaili14 = matcher.findTemplate(bmp14, "step14_出征_cond.jpg", 1440, "4% 13.6% 95.8% 39.8%", s14.threshold) != null
                    if (hasKaili14) {
                        val m14 = findAndClickMarchButton(bmp14, s14, config)
                        if (m14 != null) {
                            statusCallback("14 再次出征 (${m14.matchedText})", loopCount)
                        }
                    }
                } else {
                    var clicked14: TextMatch? = null
                    for (attempt in 1..3) {
                        val bmp14 = screenProvider() ?: break
                        clicked14 = findAndClickMarchButton(bmp14, s14, config)
                        if (clicked14 != null) break
                        if (attempt < 3) delay(400)
                    }
                    if (clicked14 != null) {
                        statusCallback("14 全队列再出征 (${clicked14.matchedText})", loopCount)
                    } else {
                        statusCallback("14 未找到出征，回01重启", loopCount)
                        return
                    }
                }
            }

            clickImageStep(StepConfigManager.get(context, 15), "step15_判定撞车_cond.png", "step15_判定撞车_click.png", null, config)
            if (clickImageStep(StepConfigManager.get(context, 16), "step16_返回重启_cond.png", "step16_返回重启_click.png", null, config)) {
                waitBeforeStep(1.0, config)
                return
            }
        }

        // Step 17 ~ 21
        clickImageStep(StepConfigManager.get(context, 17), "step17_治疗_cond.png", "step17_治疗_click.png", "70.5% 54.4% 100% 90.2%", config)

        val s18 = StepConfigManager.get(context, 18)
        if (s18.enabled) {
            waitBeforeStep(s18.preDelaySec, config)
            val bmp18 = screenProvider()
            if (bmp18 != null) {
                val m18 = matcher.findTemplate(bmp18, "step18_免费治疗_cond.png", 1440, s18.roi, s18.threshold)
                if (m18 != null) {
                    statusCallback(s18.name, loopCount)
                    tapPoint(m18.x, m18.y, config)
                }
            }
        }

        clickTextStep(StepConfigManager.get(context, 19), config)
        clickTextStep(StepConfigManager.get(context, 20), config)
        clickImageStep(StepConfigManager.get(context, 21), "step21_退出治疗_cond.png", "step21_退出治疗_click.png", null, config)
    }
}
