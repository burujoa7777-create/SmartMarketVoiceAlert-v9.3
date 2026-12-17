package com.example.bitcoinvoicealert

import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/** JSON (de)serialisation of the watchlist / index list, shared by the app and the background service. */
object WatchlistJson {

    fun toJson(list: List<WatchlistItem>): String {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("ticker", item.ticker)
                put("companyName", item.companyName)
                put("targetPrice", item.targetPrice ?: JSONObject.NULL)
                put("showOnMarquee", item.showOnMarquee)
                put("alertEnabled", item.alertEnabled)
                put("targetTriggered", item.targetTriggered)
                put("currentPrice", item.currentPrice)
                put("changePercent", item.changePercent)
                put("changeAmount", item.changeAmount)
                put("session", item.session)
                put("kind", item.kind)
                put("targetAlert", item.targetAlert)
                put("targetSide", item.targetSide)
            })
        }
        return arr.toString()
    }

    fun parse(json: String?): MutableList<WatchlistItem> {
        val out = mutableListOf<WatchlistItem>()
        if (json.isNullOrBlank()) return out
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val tp = if (o.isNull("targetPrice")) null else o.optDouble("targetPrice", Double.NaN)
                out.add(
                    WatchlistItem(
                        id = o.optString("id", i.toString()),
                        ticker = o.optString("ticker", ""),
                        companyName = o.optString("companyName", ""),
                        targetPrice = if (tp != null && !tp.isNaN() && tp > 0.0) tp else null,
                        showOnMarquee = o.optBoolean("showOnMarquee", true),
                        alertEnabled = o.optBoolean("alertEnabled", true),
                        targetTriggered = o.optBoolean("targetTriggered", false),
                        currentPrice = o.optDouble("currentPrice", 0.0),
                        changePercent = o.optDouble("changePercent", 0.0),
                        changeAmount = o.optDouble("changeAmount", 0.0),
                        session = o.optString("session", "REGULAR"),
                        kind = o.optString("kind", "STOCK"),
                        targetAlert = o.optBoolean("targetAlert", true),
                        targetSide = o.optInt("targetSide", 0)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }
}

/** Alert decisions shared by the app (screen on) and the foreground service (screen off). */
object AlertEngine {

    class TargetEval(
        val stocks: List<WatchlistItem>,
        val indices: List<WatchlistItem>,
        val messages: List<String>
    )

    class SpeechOptions(
        val lang: String,
        val indexFirst: Boolean,
        val marketChange: Boolean,
        val prevAlertChange: Boolean,
        val fearGreed: Boolean
    )

    fun formatStockValue(price: Double, ticker: String, lang: String, spoken: Boolean): String {
        return if (ticker.endsWith(".KS") || ticker.endsWith(".KQ") || price >= 10000.0) {
            MarketRepository.formatKrw(price, lang, spoken)
        } else {
            "$" + NumberFormat.getNumberInstance(Locale.US).format(price)
        }
    }

    fun hasAnyTarget(stocks: List<WatchlistItem>, indices: List<WatchlistItem>): Boolean =
        stocks.any { it.targetPrice != null && it.targetAlert } || indices.any { it.targetPrice != null && it.targetAlert }

    /**
     * Updates the target state of every item (always, so crossings are tracked) and returns the messages
     * that should be announced ([targetOn] = global target-alert switch, item.targetAlert = per item switch).
     * Stocks alert when price >= target; indices alert whenever the price crosses the target up or down.
     */
    fun evaluateTargets(
        stocks: List<WatchlistItem>,
        indices: List<WatchlistItem>,
        lang: String,
        indexFirst: Boolean,
        targetOn: Boolean
    ): TargetEval {
        val stockMsgs = mutableListOf<String>()
        val indexMsgs = mutableListOf<String>()
        val newStocks = stocks.map { item ->
            val target = item.targetPrice
            if (target != null && target > 0.0 && item.currentPrice > 0.0) {
                val reached = item.currentPrice >= target
                if (reached && !item.targetTriggered) {
                    if (targetOn && item.targetAlert) {
                        val t = formatStockValue(target, item.ticker, lang, true)
                        val p = formatStockValue(item.currentPrice, item.ticker, lang, true)
                        stockMsgs.add(
                            if (lang == "EN") "${item.companyName} reached target price $t (current $p)."
                            else "${item.companyName} 지정가 $t 도달. 현재가 $p."
                        )
                    }
                    item.copy(targetTriggered = true)
                } else if (!reached && item.targetTriggered) {
                    item.copy(targetTriggered = false)
                } else {
                    item
                }
            } else {
                item
            }
        }
        val newIndices = indices.map { item ->
            val target = item.targetPrice
            if (target != null && target > 0.0 && item.currentPrice > 0.0) {
                val (state, crossing) = MarketRepository.evaluateCryptoTarget(CryptoTarget(target, item.targetSide), item.currentPrice)
                if (crossing != 0 && targetOn && item.targetAlert) {
                    indexMsgs.add(MarketRepository.indexTargetMessage(item, lang, target, item.currentPrice, crossing))
                }
                if (state.side != item.targetSide) item.copy(targetSide = state.side) else item
            } else {
                item
            }
        }
        val msgs = if (indexFirst) indexMsgs + stockMsgs else stockMsgs + indexMsgs
        return TargetEval(newStocks, newIndices, msgs)
    }

    private fun directionText(change: Double, lang: String): String =
        if (lang == "EN") (if (change >= 0.0) "up" else "down") else (if (change >= 0.0) "상승" else "하락")

    private fun changeParts(
        marketChangePercent: Double,
        currentPrice: Double,
        prevPrice: Double?,
        opt: SpeechOptions
    ): List<String> {
        val lang = opt.lang
        val parts = mutableListOf<String>()
        if (opt.marketChange) {
            val dir = directionText(marketChangePercent, lang)
            val v = String.format(if (lang == "EN") Locale.US else Locale.KOREA, "%.2f", abs(marketChangePercent))
            parts.add(if (lang == "EN") "market $dir $v percent" else "당일 $dir ${v}퍼센트")
        }
        if (opt.prevAlertChange && prevPrice != null && prevPrice > 0.0 && currentPrice > 0.0) {
            val prevPct = ((currentPrice - prevPrice) / prevPrice) * 100.0
            val dir = directionText(prevPct, lang)
            val v = String.format(if (lang == "EN") Locale.US else Locale.KOREA, "%.2f", abs(prevPct))
            parts.add(if (lang == "EN") "$dir $v percent since previous alert" else "이전 알림 대비 $dir ${v}퍼센트")
        }
        return parts
    }

    /** periodic ("repeat") reading. Returns "" when nothing is selected. */
    fun buildRepeatSpeech(
        stocks: List<WatchlistItem>,
        indices: List<WatchlistItem>,
        fngValue: Int,
        fngClass: String,
        opt: SpeechOptions,
        prev: MutableMap<String, Double>
    ): String {
        val lang = opt.lang
        val en = lang == "EN"
        val stockSb = StringBuilder()
        val indexSb = StringBuilder()
        val readStocks = stocks.filter { it.alertEnabled && it.currentPrice > 0.0 }
        val readIndices = indices.filter { it.alertEnabled && it.currentPrice > 0.0 }

        readStocks.forEach { st ->
            val priceStr = formatStockValue(st.currentPrice, st.ticker, lang, true)
            val parts = changeParts(st.changePercent, st.currentPrice, prev[st.ticker], opt)
            val changeText = if (parts.isNotEmpty()) ", " + parts.joinToString(", ") else ""
            val sw = MarketRepository.sessionLabel(st.session, lang, true).let { if (it.isEmpty()) "" else "$it " }
            if (en) stockSb.append("${st.companyName}, $sw$priceStr$changeText. ")
            else stockSb.append("${st.companyName} ${sw}현재가 $priceStr$changeText. ")
        }
        readIndices.forEach { ix ->
            val valueStr = MarketRepository.formatIndexValue(ix, ix.currentPrice, lang, true)
            val parts = changeParts(ix.changePercent, ix.currentPrice, prev[ix.ticker], opt)
            val changeText = if (parts.isNotEmpty()) ", " + parts.joinToString(", ") else ""
            if (en) indexSb.append("${ix.companyName}, $valueStr$changeText. ")
            else indexSb.append("${ix.companyName} $valueStr$changeText. ")
        }

        val sb = StringBuilder()
        if (opt.indexFirst) {
            sb.append(indexSb).append(stockSb)
        } else {
            sb.append(stockSb).append(indexSb)
        }
        if (opt.fearGreed) {
            if (en) sb.append("Fear and Greed index $fngValue, $fngClass.")
            else sb.append("공포 탐욕 지수 ${fngValue}점, ${MarketRepository.localizeFearGreed(fngClass, "KO")}.")
        }

        readStocks.forEach { prev[it.ticker] = it.currentPrice }
        readIndices.forEach { prev[it.ticker] = it.currentPrice }
        return sb.toString().trim()
    }
}
