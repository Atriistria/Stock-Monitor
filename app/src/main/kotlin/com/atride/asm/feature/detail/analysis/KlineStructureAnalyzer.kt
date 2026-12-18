package com.atride.asm.feature.detail.analysis

import androidx.compose.runtime.Immutable
import com.atride.asm.core.model.CandleBar
import java.util.Locale
import kotlin.math.abs

enum class KlineTrendStage {
    BULL_TREND,
    REBOUND_PULLBACK,
    BOTTOM_BASE,
    RANGE_CONSOLIDATION,
    WEAK_REBOUND,
    BEAR_DOWNTREND
}

enum class MaSlopeDirection {
    RISING,
    FLAT,
    FALLING
}

enum class MaLineKind {
    MA5,
    MA10,
    MA20,
    MA60
}

@Immutable
data class MaLineReading(
    val kind: MaLineKind,
    val value: Double,
    val diffPctFromClose: Double,
    val isPriceAbove: Boolean,
    val slope: MaSlopeDirection? = null
)

@Immutable
data class KlineStructureReport(
    val latestClose: Double,
    val latestDate: String,
    val lookbackBars: Int,
    val stage: KlineTrendStage,
    val recentLow: Double,
    val recentLowDate: String,
    val recentHigh: Double,
    val recentHighDate: String,
    val lowCameBeforeHigh: Boolean,
    val waveSpanPct: Double,
    val rallyFromLowPct: Double,
    val pullbackFromHighPct: Double,
    val rangePositionPct: Double,
    val supportPrice: Double,
    val supportSourceZh: String,
    val supportSourceEn: String,
    val resistancePrice: Double,
    val resistanceSourceZh: String,
    val resistanceSourceEn: String,
    val maReadings: List<MaLineReading>,
    val ma20Slope: MaSlopeDirection,
    val volRatio3v20: Double,
    val change3BarsPct: Double,
    val rsi14: Double?,
    val macdHist: Double?,
    val macdHistExpandingUp: Boolean,
    val stageHeadlineZh: String,
    val stageHeadlineEn: String,
    val waveNarrativeZh: String,
    val waveNarrativeEn: String,
    val volumePriceReadZh: String,
    val volumePriceReadEn: String,
    val indicatorReadZh: String,
    val indicatorReadEn: String,
    val bullishConditionZh: String,
    val bullishConditionEn: String,
    val bearishInvalidationZh: String,
    val bearishInvalidationEn: String
)

/**
 * 纯确定性 K 线看图拆解引擎（零网络、零 Token、完整双语）：
 * - 基于当前图表真实 K 线自动提取波段高低点（如 71.34 → 78.69 → 回踩）、支撑/压力位、四条均线斜率与量价结构；
 * - 将抽象指标翻译成白话趋势定性与可验证的「看涨确认 / 看跌失效」多空剧本，帮助看懂图形结构而非事后猜涨跌。
 */
object KlineStructureAnalyzer {

    fun analyze(candles: List<CandleBar>): KlineStructureReport? {
        if (candles.size < 8) return null

        val last = candles.last()
        val close = last.close
        if (!close.isFinite() || close <= 0.0) return null

        val lookback = minOf(candles.size, 45)
        val window = candles.takeLast(lookback)

        var lowIdx = 0
        var highIdx = 0
        for (i in window.indices) {
            if (window[i].low < window[lowIdx].low) lowIdx = i
            if (window[i].high > window[highIdx].high) highIdx = i
        }
        val recentLow = window[lowIdx].low
        val recentLowDate = window[lowIdx].date
        val recentHigh = window[highIdx].high
        val recentHighDate = window[highIdx].date
        val lowCameBeforeHigh = lowIdx < highIdx

        val spanRange = (recentHigh - recentLow).coerceAtLeast(0.01)
        val waveSpanPct = if (recentLow > 0.0) (recentHigh - recentLow) / recentLow * 100.0 else 0.0
        val rallyFromLowPct = if (recentLow > 0.0) (close - recentLow) / recentLow * 100.0 else 0.0
        val pullbackFromHighPct = if (recentHigh > 0.0) (close - recentHigh) / recentHigh * 100.0 else 0.0
        val rangePositionPct = ((close - recentLow) / spanRange * 100.0).coerceIn(0.0, 100.0)

        // 读取或兜底计算四条均线
        val ma5 = resolveMa(candles, 5) { it.ma5 }
        val ma10 = resolveMa(candles, 10) { it.ma10 }
        val ma20 = resolveMa(candles, 20) { it.ma20 }
        val ma60 = resolveMa(candles, 60) { it.ma60 }

        val ma20Prev = if (candles.size >= 25) {
            resolveMa(candles.dropLast(5), 20) { it.ma20 }
        } else {
            Double.NaN
        }
        val ma20Slope = when {
            !ma20.isFinite() || !ma20Prev.isFinite() || ma20Prev <= 0.0 -> MaSlopeDirection.FLAT
            (ma20 - ma20Prev) / ma20Prev > 0.008 -> MaSlopeDirection.RISING
            (ma20 - ma20Prev) / ma20Prev < -0.008 -> MaSlopeDirection.FALLING
            else -> MaSlopeDirection.FLAT
        }

        val maReadings = buildList {
            fun addIfValid(kind: MaLineKind, v: Double, slope: MaSlopeDirection? = null) {
                if (v.isFinite() && v > 0.0) {
                    val diffPct = (close - v) / v * 100.0
                    add(
                        MaLineReading(
                            kind = kind,
                            value = v,
                            diffPctFromClose = diffPct,
                            isPriceAbove = close >= v,
                            slope = slope
                        )
                    )
                }
            }
            addIfValid(MaLineKind.MA5, ma5)
            addIfValid(MaLineKind.MA10, ma10)
            addIfValid(MaLineKind.MA20, ma20, slope = ma20Slope)
            addIfValid(MaLineKind.MA60, ma60)
        }

        // 近 3 根 vs 近 20 根量价对比
        val avgVol20 = candles.takeLast(minOf(candles.size, 20)).map { it.volume.toDouble() }.average()
        val avgVol3 = candles.takeLast(minOf(candles.size, 3)).map { it.volume.toDouble() }.average()
        val volRatio3v20 = if (avgVol20 > 0.0) avgVol3 / avgVol20 else 1.0

        val base3Idx = (candles.size - 4).coerceAtLeast(0)
        val base3Close = candles[base3Idx].close
        val change3BarsPct = if (base3Close > 0.0) (close - base3Close) / base3Close * 100.0 else 0.0

        val rsi14 = computeLastRsi14(candles)
        val (macdHist, macdExpandingUp) = computeLastMacdHist(candles)

        val aboveMa5 = ma5.isFinite() && close >= ma5
        val aboveMa10 = ma10.isFinite() && close >= ma10
        val aboveMa20 = ma20.isFinite() && close >= ma20
        val aboveMa60 = ma60.isFinite() && close >= ma60
        val bullMaStack = ma5.isFinite() && ma10.isFinite() && ma20.isFinite() &&
            ma5 >= ma10 && ma10 >= ma20
        val bearMaStack = ma5.isFinite() && ma10.isFinite() && ma20.isFinite() &&
            close < ma5 && ma5 < ma10 && ma10 < ma20

        // 趋势阶段定性：优先区分「仍在沿短线推进的多头趋势」与「冲高后已跌破黄线回踩蓄势」
        val stage = when {
            lowCameBeforeHigh && waveSpanPct >= 4.5 &&
                pullbackFromHighPct <= -2.5 && !aboveMa5 && rallyFromLowPct >= 1.5 &&
                (aboveMa20 || rangePositionPct >= 28.0) -> KlineTrendStage.REBOUND_PULLBACK

            aboveMa20 && aboveMa5 && (bullMaStack || ma20Slope == MaSlopeDirection.RISING) &&
                pullbackFromHighPct > -4.0 -> KlineTrendStage.BULL_TREND

            lowCameBeforeHigh && waveSpanPct >= 4.5 &&
                pullbackFromHighPct <= -2.0 && rallyFromLowPct >= 1.5 &&
                (aboveMa20 || rangePositionPct >= 28.0) -> KlineTrendStage.REBOUND_PULLBACK

            bearMaStack && ma20Slope == MaSlopeDirection.FALLING && rangePositionPct < 35.0 ->
                KlineTrendStage.BEAR_DOWNTREND

            !aboveMa20 && ma20Slope == MaSlopeDirection.FALLING && rallyFromLowPct >= 3.0 ->
                KlineTrendStage.WEAK_REBOUND

            rangePositionPct <= 35.0 && ma20Slope != MaSlopeDirection.RISING ->
                KlineTrendStage.BOTTOM_BASE

            else -> KlineTrendStage.RANGE_CONSOLIDATION
        }

        // 关键支撑与压力位选择（优先紧贴当前价的有效结构位）
        val (supportPrice, supportSourceZh, supportSourceEn) = pickSupport(
            close = close,
            recentLow = recentLow,
            ma10 = ma10,
            ma20 = ma20,
            ma60 = ma60
        )
        val (resistancePrice, resistanceSourceZh, resistanceSourceEn) = pickResistance(
            close = close,
            recentHigh = recentHigh,
            ma20 = ma20,
            ma60 = ma60
        )

        val (stageHeadlineZh, stageHeadlineEn) = buildStageHeadline(
            stage = stage,
            aboveMa20 = aboveMa20,
            aboveMa60 = aboveMa60,
            ma20Slope = ma20Slope
        )

        val (waveNarrativeZh, waveNarrativeEn) = buildWaveNarrative(
            lookback = lookback,
            recentLow = recentLow,
            recentLowDate = recentLowDate,
            recentHigh = recentHigh,
            recentHighDate = recentHighDate,
            lowCameBeforeHigh = lowCameBeforeHigh,
            waveSpanPct = waveSpanPct,
            rallyFromLowPct = rallyFromLowPct,
            pullbackFromHighPct = pullbackFromHighPct,
            rangePositionPct = rangePositionPct
        )

        val (volumePriceReadZh, volumePriceReadEn) = buildVolumePriceRead(
            change3BarsPct = change3BarsPct,
            volRatio3v20 = volRatio3v20
        )

        val (indicatorReadZh, indicatorReadEn) = buildIndicatorRead(
            rsi14 = rsi14,
            macdHist = macdHist,
            macdExpandingUp = macdExpandingUp
        )

        val (bullZh, bullEn, bearZh, bearEn) = buildScenarios(
            close = close,
            recentLow = recentLow,
            recentHigh = recentHigh,
            ma5 = ma5,
            ma20 = ma20,
            supportPrice = supportPrice,
            supportSourceZh = supportSourceZh,
            supportSourceEn = supportSourceEn,
            resistancePrice = resistancePrice,
            resistanceSourceZh = resistanceSourceZh,
            resistanceSourceEn = resistanceSourceEn,
            stage = stage
        )

        return KlineStructureReport(
            latestClose = close,
            latestDate = last.date,
            lookbackBars = lookback,
            stage = stage,
            recentLow = recentLow,
            recentLowDate = recentLowDate,
            recentHigh = recentHigh,
            recentHighDate = recentHighDate,
            lowCameBeforeHigh = lowCameBeforeHigh,
            waveSpanPct = waveSpanPct,
            rallyFromLowPct = rallyFromLowPct,
            pullbackFromHighPct = pullbackFromHighPct,
            rangePositionPct = rangePositionPct,
            supportPrice = supportPrice,
            supportSourceZh = supportSourceZh,
            supportSourceEn = supportSourceEn,
            resistancePrice = resistancePrice,
            resistanceSourceZh = resistanceSourceZh,
            resistanceSourceEn = resistanceSourceEn,
            maReadings = maReadings,
            ma20Slope = ma20Slope,
            volRatio3v20 = volRatio3v20,
            change3BarsPct = change3BarsPct,
            rsi14 = rsi14,
            macdHist = macdHist,
            macdHistExpandingUp = macdExpandingUp,
            stageHeadlineZh = stageHeadlineZh,
            stageHeadlineEn = stageHeadlineEn,
            waveNarrativeZh = waveNarrativeZh,
            waveNarrativeEn = waveNarrativeEn,
            volumePriceReadZh = volumePriceReadZh,
            volumePriceReadEn = volumePriceReadEn,
            indicatorReadZh = indicatorReadZh,
            indicatorReadEn = indicatorReadEn,
            bullishConditionZh = bullZh,
            bullishConditionEn = bullEn,
            bearishInvalidationZh = bearZh,
            bearishInvalidationEn = bearEn
        )
    }

    fun buildCoachAiPrompt(
        stockName: String,
        symbol: String,
        periodLabel: String,
        report: KlineStructureReport,
        isChinese: Boolean
    ): String {
        val maSummary = report.maReadings.joinToString(", ") { r ->
            "${r.kind.name}=${fmt2(r.value)}(${fmtSignedPct(r.diffPctFromClose)})"
        }
        return if (isChinese) {
            "请你以经验丰富的 K 线实战教练口吻，结合 $stockName($symbol) 当前 $periodLabel K 线手把手教我看图：" +
                "现价 ${fmt2(report.latestClose)}；近 ${report.lookbackBars} 根区间低点 ${fmt2(report.recentLow)}(${report.recentLowDate})、" +
                "高点 ${fmt2(report.recentHigh)}(${report.recentHighDate})，当前位于区间 ${report.rangePositionPct.toInt()}% 分位；" +
                "均线 $maSummary；支撑位 ${fmt2(report.supportPrice)}(${report.supportSourceZh})，压力位 ${fmt2(report.resistancePrice)}(${report.resistanceSourceZh})；" +
                "近 3 根量比 ${fmt2(report.volRatio3v20)}。" +
                "请用通俗大白话拆解：1）现在属于什么结构阶段，还能不能看涨；2）图上黄/蓝/紫/青均线此刻谁在支撑、谁在压制；3）接下来 3~5 个交易日盯哪两个价位就能分辨真突破还是假反弹？"
        } else {
            "Act as a practical chart-reading coach and walk me through $stockName ($symbol) on its $periodLabel chart: " +
                "last ${fmt2(report.latestClose)}, ${report.lookbackBars}-bar low ${fmt2(report.recentLow)} (${report.recentLowDate}) to high ${fmt2(report.recentHigh)} (${report.recentHighDate}), " +
                "range position ${report.rangePositionPct.toInt()}%; MAs: $maSummary; " +
                "support ${fmt2(report.supportPrice)} (${report.supportSourceEn}), resistance ${fmt2(report.resistancePrice)} (${report.resistanceSourceEn}); " +
                "3-bar volume ratio ${fmt2(report.volRatio3v20)}. " +
                "Explain plainly: 1) current wave structure and bullish/bearish bias; 2) which MAs are supporting vs capping price; 3) the two exact price levels to watch over the next 3–5 sessions."
        }
    }

    private fun pickSupport(
        close: Double,
        recentLow: Double,
        ma10: Double,
        ma20: Double,
        ma60: Double
    ): Triple<Double, String, String> {
        val candidates = mutableListOf<Triple<Double, String, String>>()
        if (ma20.isFinite() && ma20 > 0.0 && ma20 < close * 0.995 && ma20 >= recentLow * 0.99) {
            candidates += Triple(ma20, "紫线 MA20 生命线", "MA20 Lifeline")
        }
        if (ma60.isFinite() && ma60 > 0.0 && ma60 < close * 0.995 && ma60 >= recentLow * 0.99) {
            candidates += Triple(ma60, "青线 MA60 季线", "MA60 Trendline")
        }
        if (ma10.isFinite() && ma10 > 0.0 && ma10 < close * 0.99 && ma10 >= recentLow * 0.99) {
            candidates += Triple(ma10, "蓝线 MA10 防守线", "MA10 Support")
        }
        // 优先取距离现价适中且具备结构意义的 MA20/MA60，否则退回近期波段低点
        val maSupport = candidates
            .filter { (close - it.first) / close <= 0.08 }
            .maxByOrNull { it.first }
        return if (maSupport != null && abs(maSupport.first - recentLow) / close > 0.015) {
            maSupport
        } else {
            Triple(recentLow, "近期波段前低", "Recent Swing Low")
        }
    }

    private fun pickResistance(
        close: Double,
        recentHigh: Double,
        ma20: Double,
        ma60: Double
    ): Triple<Double, String, String> {
        val overheadMas = buildList {
            if (ma20.isFinite() && ma20 > close * 1.008 && ma20 < recentHigh * 0.985) {
                add(Triple(ma20, "紫线 MA20 压制", "MA20 Overhead"))
            }
            if (ma60.isFinite() && ma60 > close * 1.008 && ma60 < recentHigh * 0.985) {
                add(Triple(ma60, "青线 MA60 压制", "MA60 Overhead"))
            }
        }
        val nearestMa = overheadMas.minByOrNull { it.first }
        return nearestMa ?: Triple(recentHigh, "近期波段前高", "Recent Swing High")
    }

    private fun buildStageHeadline(
        stage: KlineTrendStage,
        aboveMa20: Boolean,
        aboveMa60: Boolean,
        ma20Slope: MaSlopeDirection
    ): Pair<String, String> = when (stage) {
        KlineTrendStage.BULL_TREND -> {
            val zh = if (aboveMa60) {
                "多头趋势运行中：股价稳居紫线(MA20)与青线(MA60)上方，重心持续抬升"
            } else {
                "短中期转强上攻：站稳紫线(MA20)且均线多头展开，留意上方青线压力"
            }
            val en = if (aboveMa60) {
                "Bullish uptrend: holding above both MA20 & MA60 with rising structure"
            } else {
                "Constructive rally: holding above MA20; watch MA60 overhead"
            }
            zh to en
        }
        KlineTrendStage.REBOUND_PULLBACK -> {
            val zh = if (aboveMa20) {
                "反弹后良性回踩：从前低拉升遇压回落，目前仍守在紫线(MA20)上方蓄势"
            } else {
                "反弹回踩考验支撑：冲高后回落至紫线(MA20)附近，关注前低能否守住形成抬高底"
            }
            val en = if (aboveMa20) {
                "Post-rebound pullback: digesting gains while holding above MA20 support"
            } else {
                "Pullback testing support: watch whether price forms a higher low above recent floor"
            }
            zh to en
        }
        KlineTrendStage.BOTTOM_BASE -> {
            val zh = if (ma20Slope == MaSlopeDirection.FLAT) {
                "低位横盘筑底：跌势趋缓、紫线逐步走平，等待放量突破确立右侧反转"
            } else {
                "低位探底观察：处于近期区间底部附近，先看止跌缩量与站回黄/紫线信号"
            }
            val en = if (ma20Slope == MaSlopeDirection.FLAT) {
                "Base building near lows: MA20 flattening; await volume breakout confirmation"
            } else {
                "Testing range lows: watch for selling exhaustion and reclaim of MA5/MA20"
            }
            zh to en
        }
        KlineTrendStage.WEAK_REBOUND -> {
            val zh = "弱势反抽受压：紫线(MA20)仍向下压制，反弹遇阻容易回落，追高赔率偏弱"
            val en = "Counter-trend bounce: MA20 still sloping down; rallies face overhead supply"
            zh to en
        }
        KlineTrendStage.BEAR_DOWNTREND -> {
            val zh = "空头下行趋势：均线空头排列且重心不断下移，宜等止跌企稳再谈左侧博弈"
            val en = "Bearish downtrend: stacked below falling MAs; wait for base confirmation"
            zh to en
        }
        KlineTrendStage.RANGE_CONSOLIDATION -> {
            val zh = "箱体震荡拉锯：价格围绕均线来回穿梭，适合靠下沿看支撑、靠上沿防遇阻"
            val en = "Range-bound chop: oscillating around MAs—favor support entries over breakouts"
            zh to en
        }
    }

    private fun buildWaveNarrative(
        lookback: Int,
        recentLow: Double,
        recentLowDate: String,
        recentHigh: Double,
        recentHighDate: String,
        lowCameBeforeHigh: Boolean,
        waveSpanPct: Double,
        rallyFromLowPct: Double,
        pullbackFromHighPct: Double,
        rangePositionPct: Double
    ): Pair<String, String> {
        val lowD = recentLowDate.takeLast(5)
        val highD = recentHighDate.takeLast(5)
        return if (lowCameBeforeHigh) {
            val zh = "近 $lookback 根 K 线先探低 ${fmt2(recentLow)}($lowD)，随后反弹冲高至 ${fmt2(recentHigh)}($highD，波段涨幅 +${fmt1(waveSpanPct)}%)。" +
                "现价较前高回撤 ${fmt1(pullbackFromHighPct)}%，仍高于前低 +${fmt1(rallyFromLowPct)}%，处于区间 ${rangePositionPct.toInt()}% 位置。"
            val en = "Over the last $lookback bars, price bottomed at ${fmt2(recentLow)} ($lowD) then rallied +${fmt1(waveSpanPct)}% to ${fmt2(recentHigh)} ($highD). " +
                "Now ${fmt1(pullbackFromHighPct)}% off the peak (+${fmt1(rallyFromLowPct)}% above floor), at ${rangePositionPct.toInt()}% of range."
            zh to en
        } else {
            val zh = "近 $lookback 根 K 线从高点 ${fmt2(recentHigh)}($highD) 回落至低点 ${fmt2(recentLow)}($lowD，最大振幅 ${fmt1(waveSpanPct)}%)。" +
                "现价较前低反抽 +${fmt1(rallyFromLowPct)}%，距前高仍有 ${fmt1(pullbackFromHighPct)}%，处于区间 ${rangePositionPct.toInt()}% 位置。"
            val en = "Over the last $lookback bars, price slid from ${fmt2(recentHigh)} ($highD) to ${fmt2(recentLow)} ($lowD, ${fmt1(waveSpanPct)}% swing). " +
                "Currently +${fmt1(rallyFromLowPct)}% off the low (${fmt1(pullbackFromHighPct)}% below peak), at ${rangePositionPct.toInt()}% of range."
            zh to en
        }
    }

    private fun buildVolumePriceRead(
        change3BarsPct: Double,
        volRatio3v20: Double
    ): Pair<String, String> = when {
        change3BarsPct <= -1.0 && volRatio3v20 < 0.85 -> {
            "近 3 根**缩量回调**（跌幅 ${fmt1(change3BarsPct)}%，量能仅 20 均量 ${fmt2(volRatio3v20)} 倍）：恐慌抛压不大，偏获利盘回吐洗盘特征。" to
                "Recent 3 bars show **low-volume pullback** (${fmt1(change3BarsPct)}%, ${fmt2(volRatio3v20)}× 20-bar avg vol): light selling pressure, typical constructive digestion."
        }
        change3BarsPct <= -1.0 && volRatio3v20 > 1.25 -> {
            "近 3 根**放量下跌**（跌幅 ${fmt1(change3BarsPct)}%，量能达 20 均量 ${fmt2(volRatio3v20)} 倍）：筹码松动、抛压较重，切忌急着抄底接飞刀。" to
                "Recent 3 bars show **heavy-volume selling** (${fmt1(change3BarsPct)}%, ${fmt2(volRatio3v20)}× avg vol): active distribution; avoid catching falling knives."
        }
        change3BarsPct >= 1.0 && volRatio3v20 > 1.15 -> {
            "近 3 根**放量上攻**（涨幅 +${fmt1(change3BarsPct)}%，量能 ${fmt2(volRatio3v20)} 倍）：买盘主动承接，多头进攻意愿较强。" to
                "Recent 3 bars show **volume-backed advance** (+${fmt1(change3BarsPct)}%, ${fmt2(volRatio3v20)}× avg vol): buyers stepping up with conviction."
        }
        change3BarsPct >= 1.0 && volRatio3v20 < 0.8 -> {
            "近 3 根**缩量上涨**（涨幅 +${fmt1(change3BarsPct)}%，量能仅 ${fmt2(volRatio3v20)} 倍）：跟风买盘偏弱，冲到压力位附近易遇阻回落。" to
                "Recent 3 bars show **thin-volume bounce** (+${fmt1(change3BarsPct)}%, ${fmt2(volRatio3v20)}× avg vol): weak participation; vulnerable near resistance."
        }
        else -> {
            "近 3 根**量价平稳**（涨跌 ${fmtSignedPct(change3BarsPct)}，量能 ${fmt2(volRatio3v20)} 倍）：多空暂时观望拉锯，等待放量表态方向。" to
                "Recent 3 bars show **balanced tape** (${fmtSignedPct(change3BarsPct)}, ${fmt2(volRatio3v20)}× avg vol): neutral consolidation awaiting directional volume."
        }
    }

    private fun buildIndicatorRead(
        rsi14: Double?,
        macdHist: Double?,
        macdExpandingUp: Boolean
    ): Pair<String, String> {
        val macdZh = when {
            macdHist == null -> "MACD 数据不足"
            macdHist > 0 && macdExpandingUp -> "MACD 红柱伸长（多头动能增强）"
            macdHist > 0 -> "MACD 红柱收窄（上涨动能暂缓，注意消化）"
            macdExpandingUp -> "MACD 绿柱缩短（空头动能衰减，有止跌迹象）"
            else -> "MACD 绿柱拉长（下行动能仍在释放）"
        }
        val macdEn = when {
            macdHist == null -> "MACD unavailable"
            macdHist > 0 && macdExpandingUp -> "MACD positive & expanding (bullish momentum)"
            macdHist > 0 -> "MACD positive but narrowing (cooling momentum)"
            macdExpandingUp -> "MACD negative but shrinking (downside fading)"
            else -> "MACD negative & widening (bearish pressure)"
        }
        val rsiZh = when {
            rsi14 == null -> ""
            rsi14 >= 72.0 -> "；RSI14=${fmt1(rsi14)} 偏超买，短线不宜盲目追高"
            rsi14 <= 30.0 -> "；RSI14=${fmt1(rsi14)} 进入超卖区，易触发技术反抽"
            else -> "；RSI14=${fmt1(rsi14)} 处于中性健康区"
        }
        val rsiEn = when {
            rsi14 == null -> ""
            rsi14 >= 72.0 -> "; RSI14=${fmt1(rsi14)} overbought (poor chase risk/reward)"
            rsi14 <= 30.0 -> "; RSI14=${fmt1(rsi14)} oversold (bounce watch)"
            else -> "; RSI14=${fmt1(rsi14)} neutral"
        }
        return (macdZh + rsiZh) to (macdEn + rsiEn)
    }

    private fun buildScenarios(
        close: Double,
        recentLow: Double,
        recentHigh: Double,
        ma5: Double,
        ma20: Double,
        supportPrice: Double,
        supportSourceZh: String,
        supportSourceEn: String,
        resistancePrice: Double,
        resistanceSourceZh: String,
        resistanceSourceEn: String,
        stage: KlineTrendStage
    ): Quadruple<String, String, String, String> {
        val reclaimTarget = when {
            ma5.isFinite() && close < ma5 -> "黄线 MA5(${fmt2(ma5)})"
            ma20.isFinite() && close < ma20 -> "紫线 MA20(${fmt2(ma20)})"
            else -> "${resistanceSourceZh}(${fmt2(resistancePrice)})"
        }
        val reclaimTargetEn = when {
            ma5.isFinite() && close < ma5 -> "MA5 (${fmt2(ma5)})"
            ma20.isFinite() && close < ma20 -> "MA20 (${fmt2(ma20)})"
            else -> "$resistanceSourceEn (${fmt2(resistancePrice)})"
        }

        val bullZh = when (stage) {
            KlineTrendStage.REBOUND_PULLBACK, KlineTrendStage.BOTTOM_BASE, KlineTrendStage.RANGE_CONSOLIDATION ->
                "回踩缩量守住 ${fmt2(supportPrice)}（$supportSourceZh）不破，并重新放量站回 $reclaimTarget 上方 → 确认抬高底有效，有望二次挑战 ${fmt2(recentHigh)} 前高。"
            KlineTrendStage.BULL_TREND ->
                "沿着黄/蓝线稳步推进、回踩不破 ${fmt2(supportPrice)}（$supportSourceZh），放量突破 ${fmt2(resistancePrice)} → 多头趋势延续。"
            KlineTrendStage.WEAK_REBOUND, KlineTrendStage.BEAR_DOWNTREND ->
                "须先在 ${fmt2(recentLow)} 上方横盘止跌并放量站稳 ${fmt2(resistancePrice)}（$resistanceSourceZh），才算右侧反转初现；在此之前反弹仅按反抽看待。"
        }
        val bullEn = when (stage) {
            KlineTrendStage.REBOUND_PULLBACK, KlineTrendStage.BOTTOM_BASE, KlineTrendStage.RANGE_CONSOLIDATION ->
                "Hold ${fmt2(supportPrice)} ($supportSourceEn) on light volume and reclaim $reclaimTarget with rising volume → confirms a higher low targeting ${fmt2(recentHigh)}."
            KlineTrendStage.BULL_TREND ->
                "Hold pullbacks above ${fmt2(supportPrice)} ($supportSourceEn) and clear ${fmt2(resistancePrice)} on volume → uptrend continuation."
            KlineTrendStage.WEAK_REBOUND, KlineTrendStage.BEAR_DOWNTREND ->
                "Must build a base above ${fmt2(recentLow)} and reclaim ${fmt2(resistancePrice)} ($resistanceSourceEn) on volume before treating bounces as a true reversal."
        }

        val hardFloorNoteZh = if (abs(supportPrice - recentLow) / close > 0.015) {
            "若放量跌破 ${fmt2(supportPrice)}（$supportSourceZh），进一步击穿前低 ${fmt2(recentLow)} → 反弹结构破坏，看涨逻辑失效，严防再下台阶。"
        } else {
            "若收盘放量有效跌穿前低 ${fmt2(recentLow)} → 说明当前区间支撑失守，反弹/筑底逻辑失效，需果断防守避免深套。"
        }
        val hardFloorNoteEn = if (abs(supportPrice - recentLow) / close > 0.015) {
            "A volume breakdown below ${fmt2(supportPrice)} ($supportSourceEn) and prior low ${fmt2(recentLow)} invalidates the bullish setup."
        } else {
            "A high-volume close below floor ${fmt2(recentLow)} breaks range support and invalidates the rebound thesis."
        }

        return Quadruple(bullZh, bullEn, hardFloorNoteZh, hardFloorNoteEn)
    }

    private fun resolveMa(candles: List<CandleBar>, period: Int, selector: (CandleBar) -> Double): Double {
        val lastVal = selector(candles.last())
        if (lastVal.isFinite() && lastVal > 0.0) return lastVal
        if (candles.size < period) return Double.NaN
        return candles.takeLast(period).map { it.close }.average()
    }

    private fun computeLastRsi14(candles: List<CandleBar>): Double? {
        if (candles.size <= 14) return null
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1..14) {
            val delta = candles[i].close - candles[i - 1].close
            if (delta > 0) avgGain += delta else avgLoss += -delta
        }
        avgGain /= 14.0
        avgLoss /= 14.0
        for (i in 15 until candles.size) {
            val delta = candles[i].close - candles[i - 1].close
            val gain = if (delta > 0) delta else 0.0
            val loss = if (delta < 0) -delta else 0.0
            avgGain = (avgGain * 13.0 + gain) / 14.0
            avgLoss = (avgLoss * 13.0 + loss) / 14.0
        }
        return if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss))
    }

    private fun computeLastMacdHist(candles: List<CandleBar>): Pair<Double?, Boolean> {
        if (candles.size < 26) return null to false
        var ema12 = candles[0].close
        var ema26 = candles[0].close
        var dea = 0.0
        val k12 = 2.0 / 13.0
        val k26 = 2.0 / 27.0
        val k9 = 2.0 / 10.0
        var prevHist = 0.0
        var curHist = 0.0
        for (i in candles.indices) {
            val c = candles[i].close
            if (i > 0) {
                ema12 = c * k12 + ema12 * (1.0 - k12)
                ema26 = c * k26 + ema26 * (1.0 - k26)
            }
            val dif = ema12 - ema26
            dea = if (i == 0) dif else dif * k9 + dea * (1.0 - k9)
            prevHist = curHist
            curHist = (dif - dea) * 2.0
        }
        return curHist to (curHist > prevHist)
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
    private fun fmtSignedPct(v: Double): String = String.format(Locale.US, "%+.1f%%", v)

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
