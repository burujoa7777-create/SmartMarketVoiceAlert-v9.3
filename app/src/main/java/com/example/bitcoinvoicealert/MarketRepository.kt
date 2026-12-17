package com.example.bitcoinvoicealert

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WatchlistItem(
    val id: String,
    val ticker: String,
    val companyName: String,
    val targetPrice: Double?,
    val showOnMarquee: Boolean,
    /** per-item "repeat alert" flag (periodic voice reading) */
    val alertEnabled: Boolean,
    val targetTriggered: Boolean = false,
    val currentPrice: Double = 0.0,
    val changePercent: Double = 0.0,
    val changeAmount: Double = 0.0,
    /** REGULAR | PRE | POST | OVERNIGHT */
    val session: String = "REGULAR",
    /** STOCK | INDEX */
    val kind: String = "STOCK",
    /** per-item "target price alert" flag */
    val targetAlert: Boolean = true,
    /** index target state: -1 below / +1 above / 0 unknown (crossing alerts) */
    val targetSide: Int = 0,
    val diag: String = ""
)

data class SymbolHit(
    val symbol: String,
    val name: String,
    val exchange: String,
    val quoteType: String = ""
)

/** target price state used by the crossing (up / down) evaluation */
data class CryptoTarget(
    val price: Double? = null,
    val side: Int = 0
)

data class MarketSnapshot(
    val upbitBtcKrw: Double,
    val upbitChangePercent: Double,
    val upbitChangeKrw: Double,
    val binanceBtcUsd: Double,
    val binanceChangePercent: Double,
    val binanceChangeUsd: Double,
    val fearGreedValue: Int,
    val fearGreedClass: String,
    val stocks: List<WatchlistItem>,
    val indices: List<WatchlistItem> = emptyList()
)

data class ChartPoint(
    val value: Float,
    val axisLabel: String,
    val open: Float = value,
    val high: Float = value,
    val low: Float = value,
    val timeMs: Long = 0L
)

data class IndexPreset(
    val ticker: String,
    val nameKo: String,
    val nameEn: String,
    val group: String
)

object MarketRepository {

    const val PREFS_NAME = "smart_market_voice_alert_prefs_v8_8"
    const val KEY_CRYPTO_TARGETS = "cryptoTargetsJson"
    const val KEY_WATCHLIST = "watchlistJson"
    const val KEY_INDEX_LIST = "indexListJson"
    const val TICKER_BINANCE = "BINANCE:BTC"
    const val TICKER_UPBIT = "UPBIT:BTC"
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    val indexPresets: List<IndexPreset> = listOf(
        IndexPreset(TICKER_BINANCE, "Binance BTC", "Binance BTC", "CRYPTO"),
        IndexPreset(TICKER_UPBIT, "Upbit BTC", "Upbit BTC", "CRYPTO"),
        IndexPreset("^KS11", "코스피", "KOSPI", "KOREA"),
        IndexPreset("^KQ11", "코스닥", "KOSDAQ", "KOREA"),
        IndexPreset("^KS200", "코스피200", "KOSPI 200", "KOREA"),
        IndexPreset("^GSPC", "S&P 500", "S&P 500", "US"),
        IndexPreset("^IXIC", "나스닥 종합", "Nasdaq Composite", "US"),
        IndexPreset("^NDX", "나스닥 100", "Nasdaq 100", "US"),
        IndexPreset("^DJI", "다우", "Dow Jones", "US"),
        IndexPreset("^RUT", "러셀 2000", "Russell 2000", "US"),
        IndexPreset("^VIX", "VIX", "VIX", "US"),
        IndexPreset("ES=F", "S&P 500 선물", "S&P 500 Futures", "FUTURES"),
        IndexPreset("NQ=F", "나스닥 100 선물", "Nasdaq 100 Futures", "FUTURES"),
        IndexPreset("YM=F", "다우 선물", "Dow Futures", "FUTURES")
    )

    fun isCryptoTicker(t: String): Boolean = t == TICKER_BINANCE || t == TICKER_UPBIT

    /** plain US ticker such as AAPL / MSTR / MSTY (no exchange suffix, no index / futures marks) */
    fun isUsTickerSymbol(t: String): Boolean = Regex("^[A-Z]{1,5}$").matches(t.trim().uppercase())

    data class IndexPresetRef(val ticker: String, val nameKo: String, val nameEn: String)

    /** tickers that belong to the "index" list */
    fun looksLikeIndexTicker(t: String): Boolean {
        val u = t.trim().uppercase()
        return u.startsWith("^") || u.endsWith("=F") || isCryptoTicker(u)
    }

    fun defaultIndexItems(lang: String): List<WatchlistItem> = listOf(
        TICKER_BINANCE to "Binance BTC",
        TICKER_UPBIT to "Upbit BTC"
    ).map { (t, n) ->
        WatchlistItem(
            id = java.util.UUID.randomUUID().toString(),
            ticker = t,
            companyName = n,
            targetPrice = null,
            showOnMarquee = true,
            alertEnabled = true,
            kind = "INDEX"
        )
    }

    /**
     * Classifies the last candle by exchange-local time of day.
     * US: 04:00-09:30 PRE, regular, 16:00-20:00 POST, 20:00-04:00 OVERNIGHT (Blue Ocean, "주간거래" in Korea).
     */
    fun classifySession(lastTs: Long, gmtOffset: Long, regStart: Long, regEnd: Long, tzName: String): String {
        if (lastTs <= 0L || regStart <= 0L || regEnd <= 0L) return "REGULAR"
        val day = 86400L
        fun tod(t: Long): Long = (((t + gmtOffset) % day) + day) % day
        val openTod = tod(regStart)
        val closeTod = tod(regEnd)
        val lastTod = tod(lastTs)
        if (openTod >= closeTod) return "REGULAR"
        val isUs = tzName == "America/New_York"
        return when {
            lastTod in openTod until closeTod -> "REGULAR"
            isUs && (lastTod >= 20L * 3600L || lastTod < 4L * 3600L) -> "OVERNIGHT"
            lastTod < openTod -> "PRE"
            else -> "POST"
        }
    }

    /** true while the US overnight session (Sun-Thu 20:00 ET -> next day 04:00 ET) is running */
    fun isUsOvernightNow(nowSec: Long, gmtOffset: Long): Boolean {
        val local = nowSec + gmtOffset
        val day = 86400L
        val epochDay = Math.floorDiv(local, day)
        val tod = Math.floorMod(local, day)
        val dow = Math.floorMod(epochDay + 4L, 7L).toInt() // 0 = Sunday
        return (tod >= 20L * 3600L && dow in 0..4) || (tod < 4L * 3600L && dow in 1..5)
    }

    private val knownCompanyNames = mapOf(
        "005930.KS" to "Samsung Elec",
        "005930" to "Samsung Elec",
        "000660.KS" to "SK Hynix",
        "373220.KS" to "LG Energy",
        "207940.KS" to "Samsung Bio",
        "IONQ" to "IonQ",
        "NVDA" to "NVIDIA",
        "AAPL" to "Apple",
        "TSLA" to "Tesla",
        "MSFT" to "Microsoft",
        "AMD" to "AMD",
        "RGTI" to "Rigetti",
        "QBTS" to "D-Wave",
        "QUBT" to "Quantum Comp",
        "PLTR" to "Palantir",
        "MSTR" to "Strategy"
    )

    fun resolveCompanyName(ticker: String, customName: String = ""): String {
        val trimmedCustom = customName.trim()
        if (trimmedCustom.isNotEmpty()) return trimmedCustom
        val clean = ticker.trim().uppercase()
        return knownCompanyNames[clean] ?: clean
    }


    // ---------- Ticker search ----------

    private class BuiltIn(val symbol: String, val name: String, val aliases: String)

    private val builtInSymbols = listOf(
        BuiltIn("005930.KS", "삼성전자", "samsung electronics samsung elec"),
        BuiltIn("000660.KS", "SK하이닉스", "sk hynix 에스케이하이닉스"),
        BuiltIn("373220.KS", "LG에너지솔루션", "lg energy solution 엘지에너지솔루션"),
        BuiltIn("207940.KS", "삼성바이오로직스", "samsung biologics"),
        BuiltIn("005380.KS", "현대차", "hyundai motor 현대자동차"),
        BuiltIn("000270.KS", "기아", "kia"),
        BuiltIn("035420.KS", "NAVER", "naver 네이버"),
        BuiltIn("035720.KS", "카카오", "kakao"),
        BuiltIn("068270.KS", "셀트리온", "celltrion"),
        BuiltIn("005490.KS", "POSCO홀딩스", "posco 포스코홀딩스"),
        BuiltIn("105560.KS", "KB금융", "kb financial 케이비금융"),
        BuiltIn("055550.KS", "신한지주", "shinhan"),
        BuiltIn("086790.KS", "하나금융지주", "hana financial"),
        BuiltIn("316140.KS", "우리금융지주", "woori financial"),
        BuiltIn("006400.KS", "삼성SDI", "samsung sdi"),
        BuiltIn("051910.KS", "LG화학", "lg chem 엘지화학"),
        BuiltIn("028260.KS", "삼성물산", "samsung c&t"),
        BuiltIn("012330.KS", "현대모비스", "hyundai mobis"),
        BuiltIn("009150.KS", "삼성전기", "samsung electro-mechanics"),
        BuiltIn("032830.KS", "삼성생명", "samsung life"),
        BuiltIn("066570.KS", "LG전자", "lg electronics 엘지전자"),
        BuiltIn("003670.KS", "포스코퓨처엠", "posco future m"),
        BuiltIn("096770.KS", "SK이노베이션", "sk innovation"),
        BuiltIn("017670.KS", "SK텔레콤", "sk telecom"),
        BuiltIn("030200.KS", "KT", "케이티"),
        BuiltIn("015760.KS", "한국전력", "kepco korea electric"),
        BuiltIn("003490.KS", "대한항공", "korean air"),
        BuiltIn("259960.KS", "크래프톤", "krafton"),
        BuiltIn("352820.KS", "하이브", "hybe"),
        BuiltIn("036570.KS", "엔씨소프트", "ncsoft"),
        BuiltIn("012450.KS", "한화에어로스페이스", "hanwha aerospace"),
        BuiltIn("329180.KS", "HD현대중공업", "hd hyundai heavy"),
        BuiltIn("086520.KQ", "에코프로", "ecopro"),
        BuiltIn("247540.KQ", "에코프로비엠", "ecopro bm"),
        BuiltIn("196170.KQ", "알테오젠", "alteogen"),
        BuiltIn("028300.KQ", "HLB", "에이치엘비"),
        BuiltIn("AAPL", "Apple", "애플"),
        BuiltIn("NVDA", "NVIDIA", "엔비디아"),
        BuiltIn("TSLA", "Tesla", "테슬라"),
        BuiltIn("MSFT", "Microsoft", "마이크로소프트"),
        BuiltIn("AMZN", "Amazon", "아마존"),
        BuiltIn("GOOGL", "Alphabet (Google)", "알파벳 구글 google"),
        BuiltIn("META", "Meta Platforms", "메타 페이스북 facebook"),
        BuiltIn("NFLX", "Netflix", "넷플릭스"),
        BuiltIn("AMD", "AMD", "에이엠디"),
        BuiltIn("INTC", "Intel", "인텔"),
        BuiltIn("AVGO", "Broadcom", "브로드컴"),
        BuiltIn("TSM", "TSMC", "대만반도체 tsmc"),
        BuiltIn("PLTR", "Palantir", "팔란티어"),
        BuiltIn("COIN", "Coinbase", "코인베이스"),
        BuiltIn("MSTR", "Strategy (MicroStrategy)", "마이크로스트래티지 스트래티지 microstrategy"),
        BuiltIn("IONQ", "IonQ", "아이온큐"),
        BuiltIn("RGTI", "Rigetti Computing", "리게티"),
        BuiltIn("QBTS", "D-Wave Quantum", "디웨이브"),
        BuiltIn("QUBT", "Quantum Computing Inc", "퀀텀컴퓨팅"),
        BuiltIn("SPY", "SPDR S&P 500 ETF", "s&p500 에스앤피"),
        BuiltIn("QQQ", "Invesco QQQ (Nasdaq 100)", "나스닥100 nasdaq")
    )

    private fun exchangeOf(symbol: String): String = when {
        symbol.endsWith(".KS") -> "KOSPI"
        symbol.endsWith(".KQ") -> "KOSDAQ"
        else -> "US"
    }

    /** Blocking (network) - call from a background thread. */
    fun searchSymbols(query: String): List<SymbolHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val ql = q.lowercase(Locale.ROOT)
        val out = LinkedHashMap<String, SymbolHit>()

        for (pr in indexPresets) {
            if (isCryptoTicker(pr.ticker)) continue
            if (pr.ticker.lowercase(Locale.ROOT).contains(ql) || pr.nameKo.lowercase(Locale.ROOT).contains(ql) ||
                pr.nameEn.lowercase(Locale.ROOT).contains(ql)
            ) {
                out[pr.ticker] = SymbolHit(pr.ticker, pr.nameKo, "INDEX", "INDEX")
            }
        }
        for (b in builtInSymbols) {
            if (b.symbol.lowercase(Locale.ROOT).contains(ql) ||
                b.name.lowercase(Locale.ROOT).contains(ql) ||
                b.aliases.lowercase(Locale.ROOT).contains(ql)
            ) {
                out[b.symbol] = SymbolHit(b.symbol, b.name, exchangeOf(b.symbol))
            }
            if (out.size >= 6) break
        }

        // 6-digit Korean code without suffix: find out whether it is KOSPI (.KS) or KOSDAQ (.KQ)
        if (q.length == 6 && q.all { it.isDigit() }) {
            for (suffix in listOf(".KS", ".KQ")) {
                val sym = "$q$suffix"
                if (out.containsKey(sym)) break
                val quote = fetchStockQuote(sym, "", "", "")
                if (quote.price > 0.0) {
                    out[sym] = SymbolHit(sym, quote.companyName, exchangeOf(sym))
                    break
                }
            }
        }

        try {
            val enc = java.net.URLEncoder.encode(q, "UTF-8")
            val url = "https://query2.finance.yahoo.com/v1/finance/search?q=$enc&quotesCount=10&newsCount=0&listsCount=0&lang=ko-KR&region=KR"
            val arr = JSONObject(httpGet(url)).optJSONArray("quotes")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val sym = o.optString("symbol", "").uppercase(Locale.ROOT)
                    val type = o.optString("quoteType", "")
                    if (sym.isEmpty() || (type != "EQUITY" && type != "ETF" && type != "INDEX")) continue
                    if (out.containsKey(sym)) continue
                    val name = o.optString("longname", "").ifBlank { o.optString("shortname", sym) }
                    val exch = o.optString("exchDisp", "").ifBlank { exchangeOf(sym) }
                    out[sym] = SymbolHit(sym, name, exch, type)
                    if (out.size >= 12) break
                }
            }
        } catch (_: Exception) {
        }
        return out.values.toList()
    }

    // ---------- Crypto (Upbit / Binance) target helpers ----------

    /** returns (new target state, crossing) where crossing = 1 (crossed up), -1 (crossed down), 0 (none) */
    fun evaluateCryptoTarget(t: CryptoTarget, price: Double): Pair<CryptoTarget, Int> {
        val target = t.price ?: return Pair(t, 0)
        if (target <= 0.0 || price <= 0.0) return Pair(t, 0)
        fun sideOf(p: Double): Int = when {
            p > target -> 1
            p < target -> -1
            else -> 0
        }
        if (t.side == 0) return Pair(t.copy(side = sideOf(price)), 0)
        if (t.side == -1 && price >= target) return Pair(t.copy(side = sideOf(price)), 1)
        if (t.side == 1 && price <= target) return Pair(t.copy(side = sideOf(price)), -1)
        return Pair(t, 0)
    }

    fun sideFor(target: Double, price: Double?): Int {
        if (price == null || price <= 0.0) return 0
        return when {
            price > target -> 1
            price < target -> -1
            else -> 0
        }
    }

    fun cryptoTargetsToJson(upbit: CryptoTarget, binance: CryptoTarget): String {
        fun one(t: CryptoTarget) = JSONObject().apply {
            if (t.price != null) put("price", t.price) else put("price", JSONObject.NULL)
            put("side", t.side)
        }
        return JSONObject().apply {
            put("UPBIT", one(upbit))
            put("BINANCE", one(binance))
        }.toString()
    }

    fun parseCryptoTargets(json: String?): Pair<CryptoTarget, CryptoTarget> {
        if (json.isNullOrBlank()) return Pair(CryptoTarget(), CryptoTarget())
        return try {
            val root = JSONObject(json)
            fun one(key: String): CryptoTarget {
                val o = root.optJSONObject(key) ?: return CryptoTarget()
                val pr = if (o.isNull("price")) null else o.optDouble("price", Double.NaN)
                val valid = if (pr != null && !pr.isNaN() && pr > 0.0) pr else null
                return CryptoTarget(valid, o.optInt("side", 0))
            }
            Pair(one("UPBIT"), one("BINANCE"))
        } catch (_: Exception) {
            Pair(CryptoTarget(), CryptoTarget())
        }
    }

    private fun trimNumber(value: Double, maxFraction: Int): String {
        return java.text.NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = maxFraction
        }.format(value)
    }

    /** spoken = true -> text for TTS / push ("원", "won", "달러", "dollars") */
    fun formatKrw(value: Double, lang: String, spoken: Boolean = false): String {
        val n = java.text.NumberFormat.getNumberInstance(Locale.KOREA).format(Math.round(value))
        return when {
            lang == "EN" && spoken -> "$n won"
            lang == "EN" -> "₩$n"
            else -> "${n}원"
        }
    }

    fun formatUsd(value: Double, lang: String, spoken: Boolean = false, fixed2: Boolean = false): String {
        val n = if (fixed2) {
            java.text.NumberFormat.getNumberInstance(Locale.US).apply {
                minimumFractionDigits = 2
                maximumFractionDigits = 2
            }.format(value)
        } else trimNumber(value, 2)
        return when {
            !spoken -> "$$n"
            lang == "EN" -> "$n dollars"
            else -> "${n}달러"
        }
    }

    fun formatCryptoPrice(exchange: String, value: Double, lang: String, spoken: Boolean = false): String {
        return if (exchange == "UPBIT") formatKrw(value, lang, spoken) else formatUsd(value, lang, spoken)
    }

    fun cryptoTargetMessage(exchange: String, lang: String, target: Double, price: Double, crossing: Int): String {
        val t = formatCryptoPrice(exchange, target, lang, true)
        val p = formatCryptoPrice(exchange, price, lang, true)
        val name = if (exchange == "UPBIT") "Upbit" else "Binance"
        return if (lang == "EN") {
            val dir = if (crossing > 0) "rose above" else "fell below"
            "$name Bitcoin $dir the target price $t. Current price $p."
        } else {
            val dir = if (crossing > 0) "상향 돌파" else "하향 돌파"
            val josa = if (exchange == "UPBIT") "을" else "를"
            "$name 비트코인이 지정가 ${t}${josa} ${dir}했습니다. 현재가 $p."
        }
    }

    fun sessionLabel(session: String, lang: String, spoken: Boolean = false): String {
        return when (session) {
            "PRE" -> if (lang == "EN") (if (spoken) "pre-market" else "Pre") else (if (spoken) "프리마켓" else "프리")
            "POST" -> if (lang == "EN") (if (spoken) "after-hours" else "After") else (if (spoken) "애프터마켓" else "애프터")
            "OVERNIGHT" -> if (lang == "EN") (if (spoken) "overnight session" else "Night") else (if (spoken) "주간거래" else "주간")
            else -> ""
        }
    }

    fun localizeFearGreed(value: String, lang: String): String {
        if (lang == "EN") return value
        return when (value.trim().lowercase(Locale.US)) {
            "extreme fear" -> "극단적 공포"
            "fear" -> "공포"
            "neutral" -> "중립"
            "greed" -> "탐욕"
            "extreme greed" -> "극단적 탐욕"
            else -> value
        }
    }

    private val pool: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newFixedThreadPool(6) { r -> Thread(r).apply { isDaemon = true } }

    private data class StockQuoteResult(
        val companyName: String,
        val price: Double,
        val changePct: Double,
        val changeAmt: Double,
        val session: String = "REGULAR",
        val tz: String = "",
        val gmtOffset: Long = 0L,
        val regularPrice: Double = 0.0,
        val lastTs: Long = 0L,
        val diag: String = ""
    )

    private fun fetchUpbitTicker(): Triple<Double, Double, Double> {
        val obj = JSONArray(httpGet("https://api.upbit.com/v1/ticker?markets=KRW-BTC")).getJSONObject(0)
        return Triple(
            obj.getDouble("trade_price"),
            obj.getDouble("signed_change_rate") * 100.0,
            obj.optDouble("signed_change_price", 0.0)
        )
    }

    private fun fetchBinanceTicker(): Triple<Double, Double, Double> {
        val obj = JSONObject(httpGet("https://api.binance.com/api/v3/ticker/24hr?symbol=BTCUSDT"))
        return Triple(
            obj.getDouble("lastPrice"),
            obj.getDouble("priceChangePercent"),
            obj.optDouble("priceChange", 0.0)
        )
    }

    fun fetchSnapshot(
        stocks: List<WatchlistItem>,
        indices: List<WatchlistItem> = emptyList(),
        customApiUrl: String = "",
        customApiKey: String = "",
        previous: MarketSnapshot? = null,
        includeFearGreed: Boolean = true
    ): MarketSnapshot {
        val nowSec = System.currentTimeMillis() / 1000L

        // --- crypto + fear & greed (each one independent, falls back to the previous value)
        val needUpbit = indices.any { it.ticker == TICKER_UPBIT }
        val needBinance = indices.any { it.ticker == TICKER_BINANCE }
        val keepUpbit = previous?.let { Triple(it.upbitBtcKrw, it.upbitChangePercent, it.upbitChangeKrw) } ?: Triple(0.0, 0.0, 0.0)
        val keepBinance = previous?.let { Triple(it.binanceBtcUsd, it.binanceChangePercent, it.binanceChangeUsd) } ?: Triple(0.0, 0.0, 0.0)
        val upbit = if (!needUpbit) keepUpbit else try {
            fetchUpbitTicker()
        } catch (_: Exception) {
            keepUpbit
        }
        val binance = if (!needBinance) keepBinance else try {
            fetchBinanceTicker()
        } catch (_: Exception) {
            keepBinance
        }
        var fngValue = previous?.fearGreedValue ?: 50
        var fngClass = previous?.fearGreedClass ?: "Neutral"
        if (includeFearGreed) {
            try {
                val fngData = JSONObject(httpGet("https://api.alternative.me/fng/?limit=1"))
                    .getJSONArray("data").getJSONObject(0)
                fngValue = fngData.getString("value").toInt()
                fngClass = fngData.getString("value_classification")
            } catch (_: Exception) {
            }
        }

        // --- Yahoo quotes, fetched in parallel
        val yahooIndices = indices.filter { !isCryptoTicker(it.ticker) }
        val futures = LinkedHashMap<String, java.util.concurrent.Future<StockQuoteResult>>()
        stocks.forEach { item ->
            futures[item.id] = pool.submit(java.util.concurrent.Callable {
                fetchStockQuote(item.ticker, item.companyName, customApiUrl, customApiKey, false)
            })
        }
        yahooIndices.forEach { item ->
            futures[item.id] = pool.submit(java.util.concurrent.Callable {
                fetchStockQuote(item.ticker, item.companyName, "", "", true)
            })
        }
        val results = HashMap<String, StockQuoteResult>()
        futures.forEach { (id, f) ->
            results[id] = try {
                f.get(25, java.util.concurrent.TimeUnit.SECONDS)
            } catch (_: Exception) {
                StockQuoteResult("", 0.0, 0.0, 0.0)
            }
        }

        // --- overnight session ("주간거래") from the Korea Investment & Securities API (when configured)
        if (kisReady()) {
            // does not depend on Yahoo's answer: plain US tickers + the New York clock decide
            val etOffset = java.util.TimeZone.getTimeZone("America/New_York").getOffset(System.currentTimeMillis()) / 1000L
            val kisItems = stocks.filter { item ->
                results[item.id] != null && isUsTickerSymbol(item.ticker) && isUsOvernightNow(nowSec, etOffset)
            }
            val kisFutures = kisItems.map { item ->
                item to pool.submit(java.util.concurrent.Callable {
                    val r = results[item.id]!!
                    kisOvernight(item, r, nowSec)
                })
            }
            kisFutures.forEach { (item, f) ->
                val refined = try {
                    f.get(20, java.util.concurrent.TimeUnit.SECONDS)
                } catch (_: Exception) {
                    null
                }
                val r = results[item.id] ?: return@forEach
                results[item.id] = refined ?: r.copy(diag = r.diag + " | KIS: no data (" + kisLastError + ")")
            }
        }

        // --- overnight (주간거래) refinement through the Yahoo quote endpoint
        val needQuote = stocks.filter { item ->
            val r = results[item.id]
            r != null && r.tz == "America/New_York" && r.gmtOffset != 0L &&
                isUsOvernightNow(nowSec, r.gmtOffset) && (r.lastTs <= 0L || nowSec - r.lastTs > 900L)
        }
        if (needQuote.isNotEmpty()) {
            val syms = needQuote.map { it.ticker.trim().uppercase() }
            val nowMs = System.currentTimeMillis()
            val qmap = if (nowMs - quoteCacheAt < 8_000L && quoteCache.keys.containsAll(syms)) {
                quoteCache
            } else {
                fetchYahooQuotes(syms).also {
                    if (it.isNotEmpty()) {
                        quoteCache = it
                        quoteCacheAt = nowMs
                    }
                }
            }
            needQuote.forEach { item ->
                val r = results[item.id] ?: return@forEach
                val q = qmap[item.ticker.trim().uppercase()]
                if (q == null) {
                    results[item.id] = r.copy(diag = r.diag + " | quote: unavailable (" + lastQuoteNote + ")")
                    return@forEach
                }
                val regular = q.optDouble("regularMarketPrice", r.regularPrice).takeIf { it > 0.0 } ?: r.regularPrice
                var cand = 0.0
                var candKey = ""
                var candTime = 0L
                for (k in listOf("overnightMarketPrice", "extendedMarketPrice", "fulldayPrice")) {
                    val v = q.optDouble(k, 0.0)
                    if (v > 0.0) {
                        cand = v
                        candKey = k
                        candTime = when (k) {
                            "overnightMarketPrice" -> q.optLong("overnightMarketTime", 0L)
                            "extendedMarketPrice" -> q.optLong("extendedMarketTime", 0L)
                            else -> 0L
                        }
                        break
                    }
                }
                val note = " | quote: state=" + q.optString("marketState", "?") + " " + candKey + "=" + cand + " t=" + candTime
                val newer = candTime <= 0L || candTime >= r.lastTs
                if (cand > 0.0 && newer && !(Math.abs(cand - regular) < 1e-9 && r.price > 0.0 && Math.abs(r.price - regular) > 1e-9)) {
                    val diff = cand - regular
                    val pct = if (regular > 0.0) diff / regular * 100.0 else 0.0
                    results[item.id] = r.copy(price = cand, changeAmt = diff, changePct = pct, session = "OVERNIGHT", diag = r.diag + note)
                } else {
                    results[item.id] = r.copy(diag = r.diag + note + " (kept chart price)")
                }
            }
        }

        fun merge(item: WatchlistItem): WatchlistItem {
            val r = results[item.id] ?: return item
            if (r.price <= 0.0) return item.copy(diag = r.diag)
            return item.copy(
                companyName = if (r.companyName.isNotBlank()) r.companyName else item.companyName,
                currentPrice = r.price,
                changePercent = r.changePct,
                changeAmount = r.changeAmt,
                session = r.session,
                diag = r.diag
            )
        }

        val updatedStocks = stocks.map { merge(it) }
        val updatedIndices = indices.map { item ->
            when (item.ticker) {
                TICKER_BINANCE -> if (binance.first > 0.0) item.copy(
                    currentPrice = binance.first, changePercent = binance.second, changeAmount = binance.third, session = "REGULAR"
                ) else item
                TICKER_UPBIT -> if (upbit.first > 0.0) item.copy(
                    currentPrice = upbit.first, changePercent = upbit.second, changeAmount = upbit.third, session = "REGULAR"
                ) else item
                else -> merge(item).copy(session = "REGULAR")
            }
        }

        return MarketSnapshot(
            upbitBtcKrw = upbit.first,
            upbitChangePercent = upbit.second,
            upbitChangeKrw = upbit.third,
            binanceBtcUsd = binance.first,
            binanceChangePercent = binance.second,
            binanceChangeUsd = binance.third,
            fearGreedValue = fngValue,
            fearGreedClass = fngClass,
            stocks = updatedStocks,
            indices = updatedIndices
        )
    }

    /** single item refresh (used by the "search any stock" selection in the full-screen view) */
    fun fetchSingleItem(item: WatchlistItem, customApiUrl: String = "", customApiKey: String = ""): WatchlistItem {
        return try {
            when (item.ticker) {
                TICKER_BINANCE -> fetchBinanceTicker().let { item.copy(currentPrice = it.first, changePercent = it.second, changeAmount = it.third) }
                TICKER_UPBIT -> fetchUpbitTicker().let { item.copy(currentPrice = it.first, changePercent = it.second, changeAmount = it.third) }
                else -> {
                    val isIdx = item.kind == "INDEX"
                    var r = fetchStockQuote(item.ticker, item.companyName, if (isIdx) "" else customApiUrl, if (isIdx) "" else customApiKey, isIdx)
                    if (!isIdx && kisReady() && isUsTickerSymbol(item.ticker)) {
                        val nowSec = System.currentTimeMillis() / 1000L
                        val etOffset = java.util.TimeZone.getTimeZone("America/New_York").getOffset(System.currentTimeMillis()) / 1000L
                        if (isUsOvernightNow(nowSec, etOffset)) r = kisOvernight(item, r, nowSec) ?: r
                    }
                    if (r.price <= 0.0) item else item.copy(
                        companyName = if (r.companyName.isNotBlank()) r.companyName else item.companyName,
                        currentPrice = r.price,
                        changePercent = r.changePct,
                        changeAmount = r.changeAmt,
                        session = if (isIdx) "REGULAR" else r.session,
                        diag = r.diag
                    )
                }
            }
        } catch (_: Exception) {
            item
        }
    }


    // ---------- Korea Investment & Securities (KIS) Open API: US overnight session ("주간거래") ----------

    private const val KIS_BASE = "https://openapi.koreainvestment.com:9443"
    private val kisLock = Any()
    @Volatile private var kisKey = ""
    @Volatile private var kisSecret = ""
    @Volatile var kisEnabled = false
    @Volatile private var kisToken: String? = null
    @Volatile private var kisTokenExpiryMs = 0L
    @Volatile private var kisTokenFailAt = 0L
    @Volatile var kisLastError = ""
    @Volatile private var kisTokenSaver: ((String, Long) -> Unit)? = null
    private val kisExcdCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    class KisQuote(val last: Double, val base: Double, val volume: Double, val excd: String)

    class KisTestResult(val ok: Boolean, val tokenOk: Boolean, val nasLast: Double, val dayLast: Double, val error: String)

    /** keys come from the app settings; the token is cached (valid ~24 h, may be issued only once a minute) */
    fun setKis(key: String, secret: String, enabled: Boolean, token: String?, expiryMs: Long, saver: ((String, Long) -> Unit)?) {
        val k = key.trim()
        val sc = secret.trim()
        synchronized(kisLock) {
            if (k != kisKey || sc != kisSecret) {
                kisToken = null
                kisTokenExpiryMs = 0L
                kisTokenFailAt = 0L
                kisExcdCache.clear()
            }
            kisKey = k
            kisSecret = sc
            kisEnabled = enabled
            if (kisToken == null && !token.isNullOrBlank() && expiryMs > System.currentTimeMillis() + 60_000L) {
                kisToken = token
                kisTokenExpiryMs = expiryMs
            }
            kisTokenSaver = saver
        }
    }

    fun kisReady(): Boolean = kisEnabled && kisKey.isNotBlank() && kisSecret.isNotBlank()

    /** loads the KIS settings from the app preferences (used by the app and by the background service) */
    fun initKisFromPrefs(prefs: android.content.SharedPreferences) {
        setKis(
            prefs.getString("kisAppKey", "") ?: "",
            prefs.getString("kisAppSecret", "") ?: "",
            prefs.getBoolean("kisEnabled", false),
            prefs.getString("kisToken", null),
            prefs.getLong("kisTokenExpiry", 0L)
        ) { tok, exp ->
            prefs.edit().putString("kisToken", tok).putLong("kisTokenExpiry", exp).apply()
        }
    }

    private fun kisAccessToken(): String? {
        val now = System.currentTimeMillis()
        kisToken?.let { if (now < kisTokenExpiryMs - 60_000L) return it }
        synchronized(kisLock) {
            val n = System.currentTimeMillis()
            kisToken?.let { if (n < kisTokenExpiryMs - 60_000L) return it }
            if (n - kisTokenFailAt < 65_000L) return null
            return try {
                val conn = (URL("$KIS_BASE/oauth2/tokenP").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("content-type", "application/json; charset=utf-8")
                }
                val body = JSONObject()
                    .put("grant_type", "client_credentials")
                    .put("appkey", kisKey)
                    .put("appsecret", kisSecret)
                    .toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                val obj = JSONObject(text)
                val token = obj.optString("access_token", "")
                if (token.isBlank()) {
                    kisLastError = "token: " + obj.optString("error_code", "http $code") + " " +
                        obj.optString("error_description", obj.optString("msg1", ""))
                    kisTokenFailAt = n
                    null
                } else {
                    val ttl = obj.optLong("expires_in", 86400L)
                    kisToken = token
                    kisTokenExpiryMs = n + ttl * 1000L
                    kisTokenSaver?.invoke(token, kisTokenExpiryMs)
                    token
                }
            } catch (e: Exception) {
                kisLastError = "token: " + (e.message ?: e.javaClass.simpleName)
                kisTokenFailAt = n
                null
            }
        }
    }

    /** one quote from the KIS overseas price API; tries the given market codes in order */
    private fun kisQuote(ticker: String, excdList: List<String>): KisQuote? {
        val token = kisAccessToken() ?: return null
        for (excd in excdList) {
            try {
                val sym = java.net.URLEncoder.encode(ticker, "UTF-8")
                val conn = (URL("$KIS_BASE/uapi/overseas-price/v1/quotations/price?AUTH=&EXCD=$excd&SYMB=$sym").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("content-type", "application/json; charset=utf-8")
                    setRequestProperty("authorization", "Bearer $token")
                    setRequestProperty("appkey", kisKey)
                    setRequestProperty("appsecret", kisSecret)
                    setRequestProperty("tr_id", "HHDFS00000300")
                    setRequestProperty("custtype", "P")
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                val obj = JSONObject(text)
                val msgCd = obj.optString("msg_cd", "")
                if (code == 401 || msgCd == "EGW00123" || msgCd == "EGW00121") {
                    kisToken = null
                    kisTokenExpiryMs = 0L
                    kisLastError = "$msgCd " + obj.optString("msg1", "token expired")
                    return null
                }
                if (obj.optString("rt_cd", "") != "0") {
                    kisLastError = "$excd $msgCd " + obj.optString("msg1", "http $code")
                    continue
                }
                val o = obj.optJSONObject("output") ?: continue
                fun num(k: String): Double = o.optString(k, "").replace(",", "").trim().toDoubleOrNull() ?: 0.0
                val last = num("last")
                if (last <= 0.0) {
                    kisLastError = "$excd no price"
                    continue
                }
                return KisQuote(last, num("base"), num("tvol"), excd)
            } catch (e: Exception) {
                kisLastError = "$excd " + (e.message ?: e.javaClass.simpleName)
            }
        }
        return null
    }

    /** US overnight session price from KIS ("주간거래": BAQ = Nasdaq, BAY = NYSE, BAA = AMEX) */
    private fun kisOvernight(item: WatchlistItem, r: StockQuoteResult, nowSec: Long): StockQuoteResult? {
        val ticker = item.ticker.trim().uppercase()
        val cached = kisExcdCache[ticker]
        val q = kisQuote(ticker, if (cached != null) listOf(cached) else listOf("BAQ", "BAY", "BAA")) ?: return null
        kisExcdCache[ticker] = q.excd
        // no trade in the overnight session yet: KIS just repeats the previous close, keep the newer after-hours price
        if (q.volume <= 0.0 && q.base > 0.0 && Math.abs(q.last - q.base) < 1e-9 && r.price > 0.0) {
            kisLastError = "${q.excd} no overnight trade yet"
            return null
        }
        val regular = if (r.regularPrice > 0.0) r.regularPrice else q.base
        val diff = if (regular > 0.0) q.last - regular else 0.0
        val pct = if (regular > 0.0) diff / regular * 100.0 else 0.0
        return r.copy(
            price = q.last,
            changeAmt = diff,
            changePct = pct,
            session = "OVERNIGHT",
            lastTs = nowSec,
            diag = r.diag + " | KIS ${q.excd}: last=${q.last} base=${q.base} vol=${q.volume}"
        )
    }

    /** connection test for the settings screen (blocking) */
    fun testKis(): KisTestResult {
        if (kisKey.isBlank() || kisSecret.isBlank()) return KisTestResult(false, false, 0.0, 0.0, "empty")
        // force a fresh check of the token only if there is none cached
        val token = kisAccessToken() ?: return KisTestResult(false, false, 0.0, 0.0, kisLastError)
        val nas = kisQuote("AAPL", listOf("NAS"))
            ?: return KisTestResult(false, true, 0.0, 0.0, kisLastError)
        val day = kisQuote("AAPL", listOf("BAQ"))
        return KisTestResult(true, token.isNotBlank(), nas.last, day?.last ?: 0.0, if (day == null) kisLastError else "")
    }

    // ---------- Yahoo crumb + quote endpoint (used for the overnight session) ----------

    @Volatile private var yCrumb: String? = null
    @Volatile private var yCookie: String = ""
    @Volatile private var yCrumbAt = 0L
    @Volatile private var yFailAt = 0L
    @Volatile var lastQuoteNote: String = ""

    private fun ensureYahooCrumb(): Boolean {
        val now = System.currentTimeMillis()
        if (yCrumb != null && now - yCrumbAt < 30L * 60L * 1000L) return true
        if (now - yFailAt < 2L * 60L * 1000L) return false
        return try {
            val c1 = (URL("https://fc.yahoo.com").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", UA)
                connectTimeout = 8000
                readTimeout = 8000
            }
            try {
                c1.responseCode
            } catch (_: Exception) {
            }
            val cookies = c1.headerFields["Set-Cookie"] ?: c1.headerFields["set-cookie"]
            val cookie = cookies?.joinToString("; ") { it.substringBefore(';') } ?: ""
            c1.disconnect()
            val c2 = (URL("https://query1.finance.yahoo.com/v1/test/getcrumb").openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Cookie", cookie)
                connectTimeout = 8000
                readTimeout = 8000
            }
            val crumb = c2.inputStream.bufferedReader().use { it.readText() }.trim()
            if (crumb.isBlank() || crumb.contains("<") || crumb.length > 64) {
                yFailAt = now
                lastQuoteNote = "no crumb"
                false
            } else {
                yCookie = cookie
                yCrumb = crumb
                yCrumbAt = now
                true
            }
        } catch (e: Exception) {
            yFailAt = now
            lastQuoteNote = "crumb error " + (e.message ?: "")
            false
        }
    }

    private fun fetchYahooQuotes(symbols: List<String>): Map<String, JSONObject> {
        if (symbols.isEmpty() || !ensureYahooCrumb()) return emptyMap()
        return try {
            val syms = java.net.URLEncoder.encode(symbols.joinToString(","), "UTF-8")
            val crumb = java.net.URLEncoder.encode(yCrumb ?: "", "UTF-8")
            val fields = "symbol,regularMarketPrice,regularMarketTime,preMarketPrice,preMarketTime,postMarketPrice,postMarketTime," +
                "extendedMarketPrice,extendedMarketTime,overnightMarketPrice,overnightMarketChange,overnightMarketChangePercent," +
                "overnightMarketTime,fulldayPrice,marketState"
            val conn = (URL("https://query2.finance.yahoo.com/v7/finance/quote?symbols=$syms&fields=$fields&crumb=$crumb&formatted=false&region=US&lang=en-US").openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Cookie", yCookie)
                connectTimeout = 8000
                readTimeout = 8000
            }
            val code = conn.responseCode
            if (code != 200) {
                yCrumb = null
                yFailAt = System.currentTimeMillis()
                lastQuoteNote = "http $code"
                return emptyMap()
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONObject(body).getJSONObject("quoteResponse").optJSONArray("result") ?: return emptyMap()
            val out = HashMap<String, JSONObject>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out[o.optString("symbol", "").uppercase()] = o
            }
            out
        } catch (e: Exception) {
            lastQuoteNote = "quote error " + (e.message ?: "")
            emptyMap()
        }
    }

    fun testCustomApi(apiUrl: String, customApiKey: String): Boolean {
        if (apiUrl.isBlank()) return false
        return try {
            // same URL rules as real quote requests: {SYMBOL} is replaced, key is appended as apikey=
            val urlWithSymbol = apiUrl.replace("{SYMBOL}", "AAPL")
            val sep = if (urlWithSymbol.contains("?")) "&" else "?"
            val finalUrl = if (customApiKey.isNotBlank()) "$urlWithSymbol${sep}apikey=$customApiKey" else urlWithSymbol
            val body = httpGet(finalUrl)
            body.isNotBlank()
        } catch (_: Exception) {
            false
        }
    }

    /** short-lived caches so the overnight probes are not repeated on every 3 s refresh */
    private class WindowCandle(val ts: Long, val close: Double, val atMs: Long)
    private val windowCache = java.util.concurrent.ConcurrentHashMap<String, WindowCandle>()
    @Volatile private var quoteCacheAt = 0L
    @Volatile private var quoteCache: Map<String, JSONObject> = emptyMap()

    /** last candle that has a close price: (timestamp seconds, close) */
    private fun lastValidCandle(resultObj: JSONObject): Pair<Long, Double> {
        val timestamps = resultObj.optJSONArray("timestamp")
        val closes = resultObj.optJSONObject("indicators")
            ?.optJSONArray("quote")
            ?.optJSONObject(0)
            ?.optJSONArray("close")
        if (timestamps != null && closes != null) {
            val len = minOf(timestamps.length(), closes.length())
            for (idx in len - 1 downTo 0) {
                if (closes.isNull(idx)) continue
                val c = closes.optDouble(idx, 0.0)
                if (c > 0.0) return Pair(timestamps.optLong(idx, 0L), c)
            }
        }
        return Pair(0L, 0.0)
    }

    private fun fetchStockQuote(
        ticker: String,
        existingCompanyName: String,
        customApiUrl: String,
        customApiKey: String,
        isIndex: Boolean = false
    ): StockQuoteResult {
        val clean = ticker.trim().uppercase()
        val fallbackName = resolveCompanyName(clean, existingCompanyName)
        if (clean.isEmpty()) return StockQuoteResult(fallbackName, 0.0, 0.0, 0.0)

        if (customApiUrl.isNotBlank() && !isIndex) {
            try {
                val urlWithSymbol = customApiUrl.replace("{SYMBOL}", clean)
                val sep = if (urlWithSymbol.contains("?")) "&" else "?"
                val finalUrl = if (customApiKey.isNotBlank()) "$urlWithSymbol${sep}apikey=$customApiKey" else urlWithSymbol
                val obj = JSONObject(httpGet(finalUrl))
                val customPrice = obj.optDouble("price", obj.optDouble("c", 0.0))
                val customPct = obj.optDouble("changePercent", obj.optDouble("dp", 0.0))
                val customAmt = obj.optDouble("changeAmount", obj.optDouble("d", 0.0))
                val nameFromApi = obj.optString("name", existingCompanyName)
                if (customPrice > 0.0) {
                    return StockQuoteResult(
                        resolveCompanyName(clean, nameFromApi), customPrice, customPct, customAmt,
                        diag = "source: custom API"
                    )
                }
            } catch (_: Exception) {
            }
        }

        return try {
            // 1-minute candles incl. pre/post market (the chart endpoint does not reliably return pre/post fields)
            val enc = java.net.URLEncoder.encode(clean, "UTF-8")
            val url = "https://query2.finance.yahoo.com/v8/finance/chart/$enc?range=1d&interval=1m&includePrePost=true"
            val root = JSONObject(httpGet(url))
            val resultObj = root.getJSONObject("chart")
                .getJSONArray("result")
                .getJSONObject(0)
            val meta = resultObj.getJSONObject("meta")
            val regularPrice = meta.optDouble("regularMarketPrice", 0.0)
            val metaPre = meta.optDouble("preMarketPrice", 0.0)
            val metaPost = meta.optDouble("postMarketPrice", 0.0)
            val prevClose = meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", regularPrice))
            val gmtOffset = meta.optLong("gmtoffset", 0L)
            val tzName = meta.optString("exchangeTimezoneName", "")
            val regularPeriod = meta.optJSONObject("currentTradingPeriod")?.optJSONObject("regular")
            val regStart = regularPeriod?.optLong("start", 0L) ?: 0L
            val regEnd = regularPeriod?.optLong("end", 0L) ?: 0L

            var (lastTs, lastClose) = lastValidCandle(resultObj)

            // "range=1d" only covers 04:00-20:00 ET. While the US overnight session (Blue Ocean, "주간거래" in Korea)
            // is running, ask for an explicit time window so overnight candles are included.
            var windowNote = ""
            val nowSecChart = System.currentTimeMillis() / 1000L
            if (!isIndex && tzName == "America/New_York" && gmtOffset != 0L &&
                isUsOvernightNow(nowSecChart, gmtOffset) && (lastTs <= 0L || nowSecChart - lastTs > 900L)
            ) {
                try {
                    val cached = windowCache[clean]
                    val ts2: Long
                    val c2: Double
                    if (cached != null && System.currentTimeMillis() - cached.atMs < 10_000L) {
                        ts2 = cached.ts
                        c2 = cached.close
                    } else {
                        val p1 = nowSecChart - 36L * 3600L
                        val p2 = nowSecChart + 300L
                        val url2 = "https://query2.finance.yahoo.com/v8/finance/chart/$enc?period1=$p1&period2=$p2&interval=1m&includePrePost=true"
                        val r2 = JSONObject(httpGet(url2)).getJSONObject("chart").getJSONArray("result").getJSONObject(0)
                        val pair = lastValidCandle(r2)
                        ts2 = pair.first
                        c2 = pair.second
                        windowCache[clean] = WindowCandle(ts2, c2, System.currentTimeMillis())
                    }
                    windowNote = if (ts2 > lastTs && c2 > 0.0) {
                        lastTs = ts2
                        lastClose = c2
                        " | window-chart: newer candle used"
                    } else {
                        " | window-chart: no newer candle"
                    }
                } catch (e: Exception) {
                    windowNote = " | window-chart error: " + (e.message ?: e.javaClass.simpleName)
                }
            }

            var session = if (isIndex) "REGULAR" else classifySession(lastTs, gmtOffset, regStart, regEnd, tzName)
            if (lastClose <= 0.0) session = "REGULAR"

            var effectivePrice = when (session) {
                "PRE", "POST", "OVERNIGHT" -> lastClose
                else -> if (regularPrice > 0.0) regularPrice else lastClose
            }
            if (effectivePrice <= 0.0) {
                effectivePrice = when {
                    metaPost > 0.0 -> { session = "POST"; metaPost }
                    metaPre > 0.0 -> { session = "PRE"; metaPre }
                    regularPrice > 0.0 -> regularPrice
                    else -> 0.0
                }
            }

            // Extended hours: change is measured against the regular-session close.
            val baseRef = when {
                session != "REGULAR" && regularPrice > 0.0 -> regularPrice
                prevClose > 0.0 -> prevClose
                else -> effectivePrice
            }
            val diffAmt = if (baseRef > 0.0) (effectivePrice - baseRef) else 0.0
            val pct = if (baseRef > 0.0) (diffAmt / baseRef) * 100.0 else 0.0
            val yahooName = meta.optString("shortName", meta.optString("longName", ""))
            val resolvedName = if (existingCompanyName.isNotBlank() && existingCompanyName != clean) {
                existingCompanyName
            } else if (knownCompanyNames.containsKey(clean)) {
                knownCompanyNames[clean]!!
            } else if (yahooName.isNotBlank()) {
                yahooName
            } else {
                clean
            }
            val lastTime = if (lastTs > 0L) {
                SimpleDateFormat("MM-dd HH:mm", Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.format(Date((lastTs + gmtOffset) * 1000L)) + " (exchange time)"
            } else "none"
            val diag = "source: Yahoo chart 1m | session=$session | lastCandle=$lastTime | regular=$regularPrice | tz=$tzName$windowNote"
            StockQuoteResult(resolvedName, effectivePrice, pct, diffAmt, session, tzName, gmtOffset, regularPrice, lastTs, diag)
        } catch (e: Exception) {
            StockQuoteResult(fallbackName, 0.0, 0.0, 0.0, diag = "chart error: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    fun fetchUpbitCandles(timeframeKey: String): List<ChartPoint> {
        val count = 30
        val endpoint = when (timeframeKey) {
            "realtime", "1m" -> "https://api.upbit.com/v1/candles/minutes/1?market=KRW-BTC&count=$count"
            "3m" -> "https://api.upbit.com/v1/candles/minutes/3?market=KRW-BTC&count=$count"
            "5m" -> "https://api.upbit.com/v1/candles/minutes/5?market=KRW-BTC&count=$count"
            "15m" -> "https://api.upbit.com/v1/candles/minutes/15?market=KRW-BTC&count=$count"
            "30m" -> "https://api.upbit.com/v1/candles/minutes/30?market=KRW-BTC&count=$count"
            "1h" -> "https://api.upbit.com/v1/candles/minutes/60?market=KRW-BTC&count=$count"
            "2h" -> "https://api.upbit.com/v1/candles/minutes/240?market=KRW-BTC&count=$count"
            "4h" -> "https://api.upbit.com/v1/candles/minutes/240?market=KRW-BTC&count=$count"
            "6h" -> "https://api.upbit.com/v1/candles/minutes/240?market=KRW-BTC&count=$count"
            "1d" -> "https://api.upbit.com/v1/candles/days?market=KRW-BTC&count=$count"
            "1y" -> "https://api.upbit.com/v1/candles/weeks?market=KRW-BTC&count=52"
            else -> "https://api.upbit.com/v1/candles/minutes/60?market=KRW-BTC&count=$count"
        }

        val rawArr = JSONArray(httpGet(endpoint))
        val ordered = mutableListOf<JSONObject>()
        for (i in rawArr.length() - 1 downTo 0) {
            ordered.add(rawArr.getJSONObject(i))
        }

        val filtered = if (timeframeKey == "2h" || timeframeKey == "6h") {
            val step = if (timeframeKey == "2h") 2 else 3
            ordered.filterIndexed { index, _ -> index % step == 0 || index == ordered.lastIndex }
        } else {
            ordered
        }

        val utcParser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        return filtered.map { obj ->
            val closePrice = obj.getDouble("trade_price").toFloat()
            val kstStr = obj.optString("candle_date_time_kst", "")
            val label = formatUpbitLabel(kstStr, timeframeKey)
            val timeMs = try {
                utcParser.parse(obj.optString("candle_date_time_utc", ""))?.time ?: 0L
            } catch (_: Exception) {
                0L
            }
            ChartPoint(
                value = closePrice,
                axisLabel = label,
                open = obj.optDouble("opening_price", closePrice.toDouble()).toFloat(),
                high = obj.optDouble("high_price", closePrice.toDouble()).toFloat(),
                low = obj.optDouble("low_price", closePrice.toDouble()).toFloat(),
                timeMs = timeMs
            )
        }
    }

    fun fetchBinanceCandles(timeframeKey: String): List<ChartPoint> {
        val (interval, limit) = when (timeframeKey) {
            "realtime", "1m" -> "1m" to 30
            "3m" -> "3m" to 30
            "5m" -> "5m" to 30
            "15m" -> "15m" to 30
            "30m" -> "30m" to 30
            "1h" -> "1h" to 24
            "2h" -> "2h" to 24
            "4h" -> "4h" to 24
            "6h" -> "6h" to 24
            "1d" -> "1d" to 30
            "1y" -> "1w" to 52
            else -> "1h" to 24
        }
        val url = "https://api.binance.com/api/v3/klines?symbol=BTCUSDT&interval=$interval&limit=$limit"
        val arr = JSONArray(httpGet(url))
        val points = mutableListOf<ChartPoint>()
        for (i in 0 until arr.length()) {
            val candle = arr.getJSONArray(i)
            val openTimeMs = candle.getLong(0)
            val closeVal = candle.getString(4).toFloat()
            points.add(
                ChartPoint(
                    value = closeVal,
                    axisLabel = formatEpochLabel(openTimeMs, timeframeKey),
                    open = candle.getString(1).toFloat(),
                    high = candle.getString(2).toFloat(),
                    low = candle.getString(3).toFloat(),
                    timeMs = openTimeMs
                )
            )
        }
        return points
    }

    fun fetchStockCandles(ticker: String, timeframeKey: String): List<ChartPoint> {
        val clean = ticker.trim().uppercase()
        val (rangeParam, intervalParam) = when (timeframeKey) {
            "realtime", "1m" -> "1d" to "1m"
            "3m" -> "1d" to "5m"
            "5m" -> "1d" to "5m"
            "15m" -> "5d" to "15m"
            "30m" -> "5d" to "30m"
            "1h" -> "5d" to "60m"
            "2h" -> "1mo" to "60m"
            "4h" -> "1mo" to "60m"
            "6h" -> "3mo" to "1d"
            "1d" -> "6mo" to "1d"
            "1y" -> "1y" to "1wk"
            else -> "5d" to "60m"
        }
        val encTicker = java.net.URLEncoder.encode(clean, "UTF-8")
        val url = "https://query2.finance.yahoo.com/v8/finance/chart/$encTicker?range=$rangeParam&interval=$intervalParam&includePrePost=true"
        val root = JSONObject(httpGet(url))
        val result = root.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        val timestamps = result.optJSONArray("timestamp") ?: JSONArray()
        val quotes = result.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0)
        val closes = quotes.optJSONArray("close") ?: JSONArray()
        val opens = quotes.optJSONArray("open")
        val highs = quotes.optJSONArray("high")
        val lows = quotes.optJSONArray("low")

        val list = mutableListOf<ChartPoint>()
        val len = minOf(timestamps.length(), closes.length())
        for (i in 0 until len) {
            if (closes.isNull(i)) continue
            val closePrice = closes.getDouble(i).toFloat()
            if (closePrice <= 0f) continue
            val tsMillis = timestamps.getLong(i) * 1000L
            fun pick(arr: JSONArray?): Float {
                if (arr == null || i >= arr.length() || arr.isNull(i)) return closePrice
                val v = arr.optDouble(i, closePrice.toDouble()).toFloat()
                return if (v > 0f) v else closePrice
            }
            list.add(
                ChartPoint(
                    value = closePrice,
                    axisLabel = formatEpochLabel(tsMillis, timeframeKey),
                    open = pick(opens),
                    high = pick(highs),
                    low = pick(lows),
                    timeMs = tsMillis
                )
            )
        }
        return if (list.size > 40) list.takeLast(40) else list
    }


    // ---------- live candle update ----------

    /** smallest positive gap between the last points = candle length */
    private fun candlePeriodMs(points: List<ChartPoint>, tfKey: String): Long {
        var best = Long.MAX_VALUE
        val from = (points.size - 12).coerceAtLeast(1)
        for (i in from until points.size) {
            val d = points[i].timeMs - points[i - 1].timeMs
            if (d > 0L && d < best) best = d
        }
        if (best != Long.MAX_VALUE) return best
        return when (tfKey) {
            "realtime", "1m" -> 60_000L
            "3m" -> 180_000L
            "5m" -> 300_000L
            "15m" -> 900_000L
            "30m" -> 1_800_000L
            "1h" -> 3_600_000L
            "2h" -> 7_200_000L
            "4h" -> 14_400_000L
            "6h" -> 21_600_000L
            "1d" -> 86_400_000L
            "1y" -> 604_800_000L
            else -> 3_600_000L
        }
    }

    /**
     * Moves the right end of the chart with the live price (like an index chart):
     * the last candle's close follows the price, high / low extend, and a new candle opens when the period rolls over.
     */
    fun applyLiveTick(points: List<ChartPoint>, price: Float, nowMs: Long, tfKey: String): List<ChartPoint> {
        if (points.isEmpty() || price <= 0f) return points
        val last = points.last()
        val period = candlePeriodMs(points, tfKey)
        if (last.timeMs > 0L && nowMs >= last.timeMs + period && Math.abs(price - last.value) > 1e-6f) {
            val steps = (nowMs - last.timeMs) / period
            val start = last.timeMs + steps * period
            val appended = points + ChartPoint(
                value = price,
                axisLabel = formatEpochLabel(start, tfKey),
                open = price,
                high = price,
                low = price,
                timeMs = start
            )
            return if (appended.size > points.size && points.size >= 40) appended.drop(1) else appended
        }
        val updated = last.copy(
            value = price,
            high = Math.max(last.high, price),
            low = Math.min(last.low, price)
        )
        return points.dropLast(1) + updated
    }

    // ---------- item formatting (stocks / indices) ----------

    /** KRW | USD | PTS (index points) | "" for plain stocks (use the stock formatter) */
    fun unitOf(item: WatchlistItem): String = when {
        item.ticker == TICKER_UPBIT -> "KRW"
        item.ticker == TICKER_BINANCE -> "USD"
        item.kind == "INDEX" -> "PTS"
        else -> ""
    }

    fun formatPoints(value: Double, lang: String, spoken: Boolean = false): String {
        val n = java.text.NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }.format(value)
        return when {
            !spoken -> n
            lang == "EN" -> "$n points"
            else -> "${n}포인트"
        }
    }

    fun formatIndexValue(item: WatchlistItem, value: Double, lang: String, spoken: Boolean = false): String =
        when (unitOf(item)) {
            "KRW" -> formatKrw(value, lang, spoken)
            "USD" -> formatUsd(value, lang, spoken, fixed2 = !spoken)
            else -> formatPoints(value, lang, spoken)
        }

    fun formatIndexDiff(item: WatchlistItem, lang: String): String {
        val up = item.changeAmount >= 0.0 && item.changePercent >= 0.0
        val arrow = if (up) "▲ " else "▼ "
        val amt = Math.abs(item.changeAmount)
        val amtTxt = when (unitOf(item)) {
            "KRW" -> formatKrw(amt, lang)
            "USD" -> formatUsd(amt, lang, fixed2 = true)
            else -> formatPoints(amt, lang)
        }
        val pct = String.format(Locale.US, "%s%.2f%%", if (item.changePercent > 0.0) "+" else "", item.changePercent)
        return "$arrow$amtTxt ($pct)"
    }

    fun indexTargetMessage(item: WatchlistItem, lang: String, target: Double, price: Double, crossing: Int): String {
        val t = formatIndexValue(item, target, lang, true)
        val p = formatIndexValue(item, price, lang, true)
        return if (lang == "EN") {
            val dir = if (crossing > 0) "rose above" else "fell below"
            "${item.companyName} $dir its target $t. Now $p."
        } else {
            val dir = if (crossing > 0) "상향 돌파" else "하향 돌파"
            "${item.companyName} 지정가 $t $dir. 현재 $p."
        }
    }

    private fun formatUpbitLabel(kstIso: String, timeframeKey: String): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.KOREA)
            val date = parser.parse(kstIso) ?: return kstIso.take(10)
            formatDateByTimeframe(date, timeframeKey)
        } catch (_: Exception) {
            kstIso.takeLast(8)
        }
    }

    fun formatEpochLabel(epochMillis: Long, timeframeKey: String): String {
        return formatDateByTimeframe(Date(epochMillis), timeframeKey)
    }

    private fun formatDateByTimeframe(date: Date, timeframeKey: String): String {
        val pattern = when (timeframeKey) {
            "1m", "3m", "5m", "15m", "30m", "1h", "2h", "4h", "6h" -> "HH:mm"
            "1d" -> "MM/dd"
            "1y" -> "yy/MM/dd"
            else -> "HH:mm"
        }
        return SimpleDateFormat(pattern, Locale.KOREA).format(date)
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0")
            connectTimeout = 8000
            readTimeout = 8000
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }
}
