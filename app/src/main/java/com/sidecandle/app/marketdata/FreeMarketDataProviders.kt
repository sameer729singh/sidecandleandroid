package com.sidecandle.app.marketdata

import com.sidecandle.app.db.MarketInstrumentEntity
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

data class HistoricalFetchResult(
    val candles: List<MarketCandle>,
    val providerId: String,
    val providerName: String,
    val latencyMs: Long,
    val previousDayHigh: Double? = null,
    val previousDayLow: Double? = null,
    val change24hPercent: Double? = null,
    val errorMessage: String? = null
)

interface MarketDataProvider {
    val providerId: String
    val displayName: String
    fun supportsInstrument(instrument: MarketInstrumentEntity): Boolean
    fun supportedTimeframes(instrument: MarketInstrumentEntity): Set<ChartTimeframe>
    fun fetchHistoricalCandles(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        limit: Int = 300
    ): HistoricalFetchResult

    fun fetchLatestQuote(instrument: MarketInstrumentEntity): LiveQuoteTick?

    fun openRealtimeStream(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        onTick: (LiveQuoteTick) -> Unit,
        onCandleUpdate: (MarketCandle) -> Unit,
        onConnected: () -> Unit,
        onDisconnected: (String) -> Unit
    ): WebSocket? = null
}

object DefaultWatchlistCatalog {
    fun defaultInstruments(): List<MarketInstrumentEntity> = listOf(
        MarketInstrumentEntity(
            symbol = "XAUUSD",
            displayName = "Gold / US Dollar",
            assetClass = "METALS",
            providerId = BinanceVisionProvider.ID,
            yahooTicker = "GC=F",
            binanceSymbol = "PAXGUSDT",
            pricePrecision = 2,
            isFavorite = true,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "EURUSD",
            displayName = "Euro / US Dollar",
            assetClass = "FOREX",
            providerId = YahooFinancePublicProvider.ID,
            yahooTicker = "EURUSD=X",
            binanceSymbol = "",
            pricePrecision = 5,
            isFavorite = true,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "GBPUSD",
            displayName = "British Pound / US Dollar",
            assetClass = "FOREX",
            providerId = YahooFinancePublicProvider.ID,
            yahooTicker = "GBPUSD=X",
            binanceSymbol = "",
            pricePrecision = 5,
            isFavorite = true,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "USDJPY",
            displayName = "US Dollar / Japanese Yen",
            assetClass = "FOREX",
            providerId = YahooFinancePublicProvider.ID,
            yahooTicker = "USDJPY=X",
            binanceSymbol = "",
            pricePrecision = 3,
            isFavorite = true,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "BTCUSDT",
            displayName = "Bitcoin / Tether",
            assetClass = "CRYPTO",
            providerId = BinanceVisionProvider.ID,
            yahooTicker = "BTC-USD",
            binanceSymbol = "BTCUSDT",
            pricePrecision = 2,
            isFavorite = true,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "ETHUSDT",
            displayName = "Ethereum / Tether",
            assetClass = "CRYPTO",
            providerId = BinanceVisionProvider.ID,
            yahooTicker = "ETH-USD",
            binanceSymbol = "ETHUSDT",
            pricePrecision = 2,
            isFavorite = true,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "NIFTY",
            displayName = "NIFTY 50 Index",
            assetClass = "INDICES",
            providerId = YahooFinancePublicProvider.ID,
            yahooTicker = "^NSEI",
            binanceSymbol = "",
            pricePrecision = 2,
            isFavorite = true,
            supportsBrokerExecution = false
        ),
        MarketInstrumentEntity(
            symbol = "SOLUSD",
            displayName = "Solana / US Dollar",
            assetClass = "CRYPTO",
            providerId = BinanceVisionProvider.ID,
            yahooTicker = "SOL-USD",
            binanceSymbol = "SOLUSDT",
            pricePrecision = 2,
            isFavorite = false,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "AUDUSD",
            displayName = "Australian Dollar / USD",
            assetClass = "FOREX",
            providerId = YahooFinancePublicProvider.ID,
            yahooTicker = "AUDUSD=X",
            binanceSymbol = "",
            pricePrecision = 5,
            isFavorite = false,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "GBPJPY",
            displayName = "British Pound / Yen",
            assetClass = "FOREX",
            providerId = YahooFinancePublicProvider.ID,
            yahooTicker = "GBPJPY=X",
            binanceSymbol = "",
            pricePrecision = 3,
            isFavorite = false,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "XAGUSD",
            displayName = "Silver / US Dollar",
            assetClass = "METALS",
            providerId = YahooFinancePublicProvider.ID,
            yahooTicker = "SI=F",
            binanceSymbol = "",
            pricePrecision = 3,
            isFavorite = false,
            supportsBrokerExecution = true
        ),
        MarketInstrumentEntity(
            symbol = "USOIL",
            displayName = "WTI Crude Oil",
            assetClass = "ENERGY",
            providerId = YahooFinancePublicProvider.ID,
            yahooTicker = "CL=F",
            binanceSymbol = "",
            pricePrecision = 2,
            isFavorite = false,
            supportsBrokerExecution = true
        )
    )

    fun inferInstrumentForBrokerSymbol(symbol: String): MarketInstrumentEntity {
        val clean = symbol.trim().uppercase(Locale.US)
        defaultInstruments().firstOrNull { it.symbol.equals(clean, ignoreCase = true) }?.let { return it }
        val isCrypto = clean.startsWith("BTC") || clean.startsWith("ETH") || clean.startsWith("SOL") || clean.endsWith("USDT")
        val binance = if (isCrypto) {
            if (clean.endsWith("USDT")) clean else "${clean.removeSuffix("USD")}USDT"
        } else ""
        val yahoo = when {
            clean == "NIFTY" || clean == "NIFTY50" -> "^NSEI"
            clean == "BANKNIFTY" -> "^NSEBANK"
            clean.startsWith("XAU") -> "GC=F"
            clean.startsWith("XAG") -> "SI=F"
            clean.endsWith("USD") && clean.length == 6 && !isCrypto -> "$clean=X"
            clean.endsWith("JPY") && clean.length == 6 -> "$clean=X"
            isCrypto -> "${clean.removeSuffix("USDT").removeSuffix("USD")}-USD"
            else -> "$clean=X"
        }
        val precision = when {
            clean.endsWith("JPY") -> 3
            clean.length == 6 && !isCrypto && !clean.startsWith("XAU") && !clean.startsWith("XAG") -> 5
            else -> 2
        }
        return MarketInstrumentEntity(
            symbol = clean,
            displayName = clean,
            assetClass = if (isCrypto) "CRYPTO" else "BROKER",
            providerId = if (isCrypto) BinanceVisionProvider.ID else YahooFinancePublicProvider.ID,
            yahooTicker = yahoo,
            binanceSymbol = binance,
            pricePrecision = precision,
            isFavorite = false,
            supportsBrokerExecution = clean != "NIFTY" && clean != "BANKNIFTY"
        )
    }
}

/**
 * Free public zero-key Binance Vision market data provider (REST + WebSocket) for Crypto pairs.
 */
class BinanceVisionProvider(
    private val httpClient: OkHttpClient = buildMarketHttpClient()
) : MarketDataProvider {
    override val providerId: String = ID
    override val displayName: String = "Binance Vision (WS)"

    override fun supportsInstrument(instrument: MarketInstrumentEntity): Boolean =
        instrument.binanceSymbol.isNotBlank()

    override fun supportedTimeframes(instrument: MarketInstrumentEntity): Set<ChartTimeframe> =
        setOf(
            ChartTimeframe.S1, ChartTimeframe.M1, ChartTimeframe.M5, ChartTimeframe.M10,
            ChartTimeframe.M15, ChartTimeframe.M30, ChartTimeframe.H1, ChartTimeframe.H4,
            ChartTimeframe.D1, ChartTimeframe.W1, ChartTimeframe.MN1
        )

    override fun fetchHistoricalCandles(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        limit: Int
    ): HistoricalFetchResult {
        val startMs = System.currentTimeMillis()
        val sym = instrument.binanceSymbol.ifBlank { return errorResult("No Binance symbol for ${instrument.symbol}") }
        val (apiInterval, needsAgg) = when (timeframe) {
            ChartTimeframe.M10 -> "5m" to true
            else -> (timeframe.binanceInterval ?: return errorResult("Timeframe ${timeframe.label} unsupported")) to false
        }
        val reqLimit = if (needsAgg) (limit * 2).coerceAtMost(1000) else limit.coerceIn(50, 500)
        val url = "https://data-api.binance.vision/api/v3/klines?symbol=$sym&interval=$apiInterval&limit=$reqLimit"
        return try {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return errorResult("Binance Vision HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                val arr = JSONArray(body)
                val parsed = mutableListOf<MarketCandle>()
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONArray(i) ?: continue
                    val openTime = row.optLong(0, 0L)
                    val open = row.optString(1).toDoubleOrNull() ?: continue
                    val high = row.optString(2).toDoubleOrNull() ?: continue
                    val low = row.optString(3).toDoubleOrNull() ?: continue
                    val close = row.optString(4).toDoubleOrNull() ?: continue
                    val volume = row.optString(5).toDoubleOrNull() ?: 0.0
                    val isClosed = i < arr.length() - 1
                    parsed += MarketCandle(openTime, open, high, low, close, volume, isClosed)
                }
                val candles = if (needsAgg) {
                    MarketDataValidator.aggregateCandles(parsed, timeframe)
                } else {
                    MarketDataValidator.sanitizeAndSortCandles(parsed)
                }
                val (pdh, pdl, chg) = fetchDailyStats(sym)
                HistoricalFetchResult(
                    candles = candles,
                    providerId = providerId,
                    providerName = displayName,
                    latencyMs = System.currentTimeMillis() - startMs,
                    previousDayHigh = pdh,
                    previousDayLow = pdl,
                    change24hPercent = chg
                )
            }
        } catch (ex: Exception) {
            errorResult("Binance Vision fetch failed: ${ex.message ?: ex.javaClass.simpleName}")
        }
    }

    private fun fetchDailyStats(binanceSymbol: String): Triple<Double?, Double?, Double?> {
        return runCatching {
            val url = "https://data-api.binance.vision/api/v3/ticker/24hr?symbol=$binanceSymbol"
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching Triple(null, null, null)
                val json = JSONObject(resp.body?.string().orEmpty())
                Triple(
                    json.optString("highPrice").toDoubleOrNull(),
                    json.optString("lowPrice").toDoubleOrNull(),
                    json.optString("priceChangePercent").toDoubleOrNull()
                )
            }
        }.getOrDefault(Triple(null, null, null))
    }

    override fun fetchLatestQuote(instrument: MarketInstrumentEntity): LiveQuoteTick? {
        val sym = instrument.binanceSymbol.ifBlank { return null }
        val url = "https://data-api.binance.vision/api/v3/ticker/bookTicker?symbol=$sym"
        return runCatching {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val json = JSONObject(resp.body?.string().orEmpty())
                val bid = json.optString("bidPrice").toDoubleOrNull() ?: return@runCatching null
                val ask = json.optString("askPrice").toDoubleOrNull() ?: bid
                LiveQuoteTick(
                    symbol = instrument.symbol,
                    bid = bid,
                    ask = ask,
                    lastPrice = (bid + ask) / 2.0,
                    timestampEpochMs = System.currentTimeMillis(),
                    providerId = providerId
                )
            }
        }.getOrNull()
    }

    override fun openRealtimeStream(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        onTick: (LiveQuoteTick) -> Unit,
        onCandleUpdate: (MarketCandle) -> Unit,
        onConnected: () -> Unit,
        onDisconnected: (String) -> Unit
    ): WebSocket? {
        val sym = instrument.binanceSymbol.lowercase(Locale.US).ifBlank { return null }
        val streamInterval = timeframe.binanceInterval ?: "1m"
        val wsUrl = "wss://data-stream.binance.vision/stream?streams=$sym@bookTicker/$sym@kline_$streamInterval"
        val req = Request.Builder().url(wsUrl).build()
        return httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                onConnected()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val root = JSONObject(text)
                    val stream = root.optString("stream")
                    val data = root.optJSONObject("data") ?: return
                    val now = System.currentTimeMillis()
                    if (stream.contains("bookTicker")) {
                        val bid = data.optString("b").toDoubleOrNull() ?: return
                        val ask = data.optString("a").toDoubleOrNull() ?: bid
                        onTick(
                            LiveQuoteTick(
                                symbol = instrument.symbol,
                                bid = bid,
                                ask = ask,
                                lastPrice = (bid + ask) / 2.0,
                                timestampEpochMs = now,
                                providerId = providerId
                            )
                        )
                    } else if (stream.contains("kline")) {
                        val k = data.optJSONObject("k") ?: return
                        val openTime = k.optLong("t", 0L)
                        val o = k.optString("o").toDoubleOrNull() ?: return
                        val h = k.optString("h").toDoubleOrNull() ?: return
                        val l = k.optString("l").toDoubleOrNull() ?: return
                        val c = k.optString("c").toDoubleOrNull() ?: return
                        val v = k.optString("v").toDoubleOrNull() ?: 0.0
                        val closed = k.optBoolean("x", false)
                        if (timeframe.binanceInterval != null) {
                            onCandleUpdate(MarketCandle(openTime, o, h, l, c, v, closed))
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onDisconnected(t.message ?: "WebSocket failure")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onDisconnected("Closed ($code): $reason")
            }
        })
    }

    private fun errorResult(msg: String) = HistoricalFetchResult(
        candles = emptyList(),
        providerId = providerId,
        providerName = displayName,
        latencyMs = 0L,
        errorMessage = msg
    )

    companion object {
        const val ID = "BINANCE_VISION"
    }
}

/**
 * Free zero-key Yahoo Finance v8 chart API provider supporting XAUUSD, EURUSD, GBPUSD, USDJPY,
 * NIFTY (^NSEI), Silver, Oil, and crypto fallback.
 */
class YahooFinancePublicProvider(
    private val httpClient: OkHttpClient = buildMarketHttpClient()
) : MarketDataProvider {
    override val providerId: String = ID
    override val displayName: String = "Yahoo Finance Live"

    override fun supportsInstrument(instrument: MarketInstrumentEntity): Boolean =
        instrument.yahooTicker.isNotBlank()

    override fun supportedTimeframes(instrument: MarketInstrumentEntity): Set<ChartTimeframe> =
        setOf(
            ChartTimeframe.M1, ChartTimeframe.M5, ChartTimeframe.M15,
            ChartTimeframe.M30, ChartTimeframe.H1, ChartTimeframe.H4,
            ChartTimeframe.D1, ChartTimeframe.W1, ChartTimeframe.MN1
        )

    override fun fetchHistoricalCandles(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        limit: Int
    ): HistoricalFetchResult {
        val startMs = System.currentTimeMillis()
        val ticker = instrument.yahooTicker.ifBlank {
            return errorResult("No Yahoo ticker configured for ${instrument.symbol}")
        }
        val interval = timeframe.yahooInterval ?: return errorResult("Timeframe ${timeframe.label} unsupported")
        val range = timeframe.yahooRange ?: "5d"
        val tickersToTry = if (ticker == "GC=F") listOf("GC=F", "XAUUSD=X") else listOf(ticker)
        val hosts = listOf("query2.finance.yahoo.com", "query1.finance.yahoo.com")
        var lastError = "Yahoo Finance unavailable for $ticker"

        for (candidateTicker in tickersToTry) {
            val encoded = URLEncoder.encode(candidateTicker, "UTF-8")
            for (host in hosts) {
                val url = "https://$host/v8/finance/chart/$encoded?interval=$interval&range=$range&includePrePost=true"
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", BROWSER_USER_AGENT)
                        .header("Accept", "application/json,text/plain,*/*")
                        .get()
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            lastError = "Yahoo Finance HTTP ${resp.code} for $candidateTicker"
                            return@use
                        }
                        val root = JSONObject(resp.body?.string().orEmpty())
                        val chart = root.optJSONObject("chart")
                        val result = chart?.optJSONArray("result")?.optJSONObject(0)
                        if (result == null) {
                            lastError = "No market chart data returned for $candidateTicker"
                            return@use
                        }
                        return parseYahooChartResult(result, timeframe, limit, startMs, candidateTicker)
                    }
                } catch (ex: Exception) {
                    lastError = "Yahoo Finance connection failed: ${ex.message ?: ex.javaClass.simpleName}"
                }
            }
        }
        return errorResult(lastError)
    }

    private fun parseYahooChartResult(
        result: JSONObject,
        timeframe: ChartTimeframe,
        limit: Int,
        startMs: Long,
        ticker: String
    ): HistoricalFetchResult {
        return try {
            run {
                val meta = result.optJSONObject("meta")
                val timestamps = result.optJSONArray("timestamp")
                    ?: return errorResult("Empty timestamp series for $ticker")
                val quote = result.optJSONObject("indicators")
                    ?.optJSONArray("quote")
                    ?.optJSONObject(0)
                    ?: return errorResult("Empty OHLC quote series for $ticker")

                val opens = quote.optJSONArray("open")
                val highs = quote.optJSONArray("high")
                val lows = quote.optJSONArray("low")
                val closes = quote.optJSONArray("close")
                val volumes = quote.optJSONArray("volume")

                val raw = mutableListOf<MarketCandle>()
                for (i in 0 until timestamps.length()) {
                    val tsSec = timestamps.optLong(i, 0L)
                    if (tsSec <= 0L) continue
                    val o = opens?.optDouble(i, Double.NaN) ?: Double.NaN
                    val h = highs?.optDouble(i, Double.NaN) ?: Double.NaN
                    val l = lows?.optDouble(i, Double.NaN) ?: Double.NaN
                    val c = closes?.optDouble(i, Double.NaN) ?: Double.NaN
                    val v = volumes?.optDouble(i, 0.0)?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                    if (!o.isFinite() || !h.isFinite() || !l.isFinite() || !c.isFinite()) continue
                    if (o <= 0.0 || h <= 0.0 || l <= 0.0 || c <= 0.0) continue
                    raw += MarketCandle(
                        openTimeEpochMs = tsSec * 1000L,
                        open = o,
                        high = maxOf(h, o, c),
                        low = minOf(l, o, c),
                        close = c,
                        volume = v,
                        isClosed = i < timestamps.length() - 1
                    )
                }

                val aggregated = if (timeframe == ChartTimeframe.H4) {
                    MarketDataValidator.aggregateCandles(raw, ChartTimeframe.H4)
                } else {
                    MarketDataValidator.sanitizeAndSortCandles(raw)
                }
                val candles = aggregated.takeLast(limit.coerceIn(50, 500))
                val prevClose = meta?.optDouble("chartPreviousClose", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                val liveLast = meta?.optDouble("regularMarketPrice", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 }
                    ?: candles.lastOrNull()?.close
                val changePct = if (prevClose != null && liveLast != null) {
                    ((liveLast - prevClose) / prevClose) * 100.0
                } else null
                val (pdh, pdl) = computePreviousDayHighLow(candles)

                HistoricalFetchResult(
                    candles = candles,
                    providerId = providerId,
                    providerName = displayName,
                    latencyMs = System.currentTimeMillis() - startMs,
                    previousDayHigh = pdh ?: meta?.optDouble("regularMarketDayHigh", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 },
                    previousDayLow = pdl ?: meta?.optDouble("regularMarketDayLow", Double.NaN)?.takeIf { it.isFinite() && it > 0.0 },
                    change24hPercent = changePct
                )
            }
        } catch (ex: Exception) {
            errorResult("Yahoo Finance connection failed: ${ex.message ?: ex.javaClass.simpleName}")
        }
    }

    override fun fetchLatestQuote(instrument: MarketInstrumentEntity): LiveQuoteTick? {
        val ticker = instrument.yahooTicker.ifBlank { return null }
        val encoded = URLEncoder.encode(ticker, "UTF-8")
        for (host in listOf("query2.finance.yahoo.com", "query1.finance.yahoo.com")) {
            val url = "https://$host/v8/finance/chart/$encoded?interval=1m&range=1d&includePrePost=true"
            val tick = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", BROWSER_USER_AGENT)
                    .header("Accept", "application/json,text/plain,*/*")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val meta = root.optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0)
                        ?.optJSONObject("meta") ?: return@runCatching null
                    val price = meta.optDouble("regularMarketPrice", Double.NaN)
                    if (!price.isFinite() || price <= 0.0) return@runCatching null
                    val halfSpread = inferNominalHalfSpread(instrument.symbol, price)
                    LiveQuoteTick(
                        symbol = instrument.symbol,
                        bid = (price - halfSpread).coerceAtLeast(0.00001),
                        ask = price + halfSpread,
                        lastPrice = price,
                        timestampEpochMs = System.currentTimeMillis(),
                        providerId = providerId
                    )
                }
            }.getOrNull()
            if (tick != null) return tick
        }
        return null
    }

    private fun computePreviousDayHighLow(candles: List<MarketCandle>): Pair<Double?, Double?> {
        if (candles.size < 2) return null to null
        val dayMs = 86_400_000L
        val latestDay = candles.last().openTimeEpochMs / dayMs
        val prevDayCandles = candles.filter { (it.openTimeEpochMs / dayMs) == latestDay - 1L }
        val source = if (prevDayCandles.isNotEmpty()) prevDayCandles else candles.dropLast(1).takeLast(24)
        if (source.isEmpty()) return null to null
        return source.maxOf { it.high } to source.minOf { it.low }
    }

    private fun inferNominalHalfSpread(symbol: String, price: Double): Double = when {
        symbol.startsWith("XAU") -> 0.12
        symbol.endsWith("JPY") -> 0.008
        price < 10.0 -> 0.00008
        else -> price * 0.00005
    }

    private fun errorResult(msg: String) = HistoricalFetchResult(
        candles = emptyList(),
        providerId = providerId,
        providerName = displayName,
        latencyMs = 0L,
        errorMessage = msg
    )

    companion object {
        const val ID = "YAHOO_FINANCE"
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}

/**
 * Global zero-key Kraken Public REST provider (OHLC + live Bid/Ask Ticker).
 * Works globally without geo-blocking for Gold (PAXGUSD), Forex (EURUSD, GBPUSD, USDJPY, AUDUSD),
 * and Crypto (BTCUSDT, ETHUSDT, SOLUSD).
 */
class KrakenPublicProvider(
    private val httpClient: OkHttpClient = buildMarketHttpClient()
) : MarketDataProvider {
    override val providerId: String = ID
    override val displayName: String = "Kraken Public Live"

    private fun krakenPairFor(symbol: String): String? = when (symbol.uppercase(Locale.US)) {
        "XAUUSD" -> "PAXGUSD"
        "EURUSD" -> "EURUSD"
        "GBPUSD" -> "GBPUSD"
        "USDJPY" -> "USDJPY"
        "AUDUSD" -> "AUDUSD"
        "BTCUSDT", "BTCUSD" -> "XBTUSD"
        "ETHUSDT", "ETHUSD" -> "ETHUSD"
        "SOLUSD", "SOLUSDT" -> "SOLUSD"
        else -> null
    }

    private fun krakenIntervalMinutes(tf: ChartTimeframe): Int? = when (tf) {
        ChartTimeframe.M1 -> 1
        ChartTimeframe.M5 -> 5
        ChartTimeframe.M15 -> 15
        ChartTimeframe.M30 -> 30
        ChartTimeframe.H1 -> 60
        ChartTimeframe.H4 -> 240
        ChartTimeframe.D1 -> 1440
        ChartTimeframe.W1 -> 10080
        else -> null
    }

    override fun supportsInstrument(instrument: MarketInstrumentEntity): Boolean =
        krakenPairFor(instrument.symbol) != null

    override fun supportedTimeframes(instrument: MarketInstrumentEntity): Set<ChartTimeframe> =
        setOf(
            ChartTimeframe.M1, ChartTimeframe.M5, ChartTimeframe.M15,
            ChartTimeframe.M30, ChartTimeframe.H1, ChartTimeframe.H4,
            ChartTimeframe.D1, ChartTimeframe.W1
        )

    override fun fetchHistoricalCandles(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        limit: Int
    ): HistoricalFetchResult {
        val startMs = System.currentTimeMillis()
        val pair = krakenPairFor(instrument.symbol)
            ?: return HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Unsupported symbol")
        val interval = krakenIntervalMinutes(timeframe)
            ?: return HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Unsupported timeframe")
        val url = "https://api.kraken.com/0/public/OHLC?pair=$pair&interval=$interval"
        return try {
            val req = Request.Builder().url(url).header("Accept", "application/json").get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Kraken HTTP ${resp.code}")
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val errors = root.optJSONArray("error")
                if (errors != null && errors.length() > 0) {
                    return HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Kraken: ${errors.optString(0)}")
                }
                val result = root.optJSONObject("result")
                    ?: return HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Empty Kraken OHLC")
                val keys = result.keys()
                var series: JSONArray? = null
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k != "last") {
                        series = result.optJSONArray(k)
                        if (series != null) break
                    }
                }
                val arr = series ?: return HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "No OHLC array")
                val parsed = mutableListOf<MarketCandle>()
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONArray(i) ?: continue
                    val tsSec = row.optLong(0, 0L)
                    val o = row.optString(1).toDoubleOrNull() ?: continue
                    val h = row.optString(2).toDoubleOrNull() ?: continue
                    val l = row.optString(3).toDoubleOrNull() ?: continue
                    val c = row.optString(4).toDoubleOrNull() ?: continue
                    val v = row.optString(6).toDoubleOrNull() ?: 0.0
                    if (tsSec > 0L) {
                        parsed += MarketCandle(tsSec * 1000L, o, h, l, c, v, i < arr.length() - 1)
                    }
                }
                val candles = MarketDataValidator.sanitizeAndSortCandles(parsed).takeLast(limit.coerceIn(50, 500))
                val (pdh, pdl, chg) = fetchTickerStats(pair)
                HistoricalFetchResult(
                    candles = candles,
                    providerId = providerId,
                    providerName = displayName,
                    latencyMs = System.currentTimeMillis() - startMs,
                    previousDayHigh = pdh,
                    previousDayLow = pdl,
                    change24hPercent = chg
                )
            }
        } catch (ex: Exception) {
            HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Kraken fetch failed: ${ex.message}")
        }
    }

    private fun fetchTickerStats(pair: String): Triple<Double?, Double?, Double?> {
        return runCatching {
            val req = Request.Builder().url("https://api.kraken.com/0/public/Ticker?pair=$pair").get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching Triple(null, null, null)
                val result = JSONObject(resp.body?.string().orEmpty()).optJSONObject("result") ?: return@runCatching Triple(null, null, null)
                val key = result.keys().takeIf { it.hasNext() }?.next() ?: return@runCatching Triple(null, null, null)
                val obj = result.optJSONObject(key) ?: return@runCatching Triple(null, null, null)
                val high24 = obj.optJSONArray("h")?.optString(1)?.toDoubleOrNull()
                val low24 = obj.optJSONArray("l")?.optString(1)?.toDoubleOrNull()
                val last = obj.optJSONArray("c")?.optString(0)?.toDoubleOrNull()
                val open = obj.optString("o").toDoubleOrNull()
                val chg = if (last != null && open != null && open > 0.0) ((last - open) / open) * 100.0 else null
                Triple(high24, low24, chg)
            }
        }.getOrDefault(Triple(null, null, null))
    }

    override fun fetchLatestQuote(instrument: MarketInstrumentEntity): LiveQuoteTick? {
        val pair = krakenPairFor(instrument.symbol) ?: return null
        return runCatching {
            val req = Request.Builder().url("https://api.kraken.com/0/public/Ticker?pair=$pair").get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val result = JSONObject(resp.body?.string().orEmpty()).optJSONObject("result") ?: return@runCatching null
                val key = result.keys().takeIf { it.hasNext() }?.next() ?: return@runCatching null
                val obj = result.optJSONObject(key) ?: return@runCatching null
                val ask = obj.optJSONArray("a")?.optString(0)?.toDoubleOrNull() ?: return@runCatching null
                val bid = obj.optJSONArray("b")?.optString(0)?.toDoubleOrNull() ?: ask
                val last = obj.optJSONArray("c")?.optString(0)?.toDoubleOrNull() ?: ((bid + ask) / 2.0)
                LiveQuoteTick(
                    symbol = instrument.symbol,
                    bid = minOf(bid, ask),
                    ask = maxOf(bid, ask),
                    lastPrice = last,
                    timestampEpochMs = System.currentTimeMillis(),
                    providerId = providerId
                )
            }
        }.getOrNull()
    }

    companion object {
        const val ID = "KRAKEN_PUBLIC"
    }
}

/**
 * Secondary free public Forex/Metals OHLC provider (`biquote.io`) used as automatic fallback
 * when Yahoo Finance is rate-limited or unavailable for FX/Gold symbols.
 */
class BiquotePublicProvider(
    private val httpClient: OkHttpClient = buildMarketHttpClient()
) : MarketDataProvider {
    override val providerId: String = ID
    override val displayName: String = "Biquote Public FX"

    override fun supportsInstrument(instrument: MarketInstrumentEntity): Boolean =
        instrument.assetClass in setOf("FOREX", "METALS")

    override fun supportedTimeframes(instrument: MarketInstrumentEntity): Set<ChartTimeframe> =
        setOf(
            ChartTimeframe.M1, ChartTimeframe.M5, ChartTimeframe.M15,
            ChartTimeframe.M30, ChartTimeframe.H1, ChartTimeframe.H4, ChartTimeframe.D1
        )

    override fun fetchHistoricalCandles(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        limit: Int
    ): HistoricalFetchResult {
        val startMs = System.currentTimeMillis()
        val interval = timeframe.biquoteInterval
            ?: return HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Unsupported TF")
        val url = "https://biquote.io/api/${instrument.symbol.uppercase(Locale.US)}/ohlc?interval=$interval&limit=${limit.coerceIn(50, 300)}"
        return try {
            val req = Request.Builder().url(url).header("Accept", "application/json").get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Biquote HTTP ${resp.code}")
                }
                val text = resp.body?.string().orEmpty().trim()
                val arr = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).optJSONArray("data") ?: JSONArray()
                val parsed = mutableListOf<MarketCandle>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val ts = obj.optLong("time", obj.optLong("timestamp", 0L))
                    val tsMs = if (ts > 10_000_000_000L) ts else ts * 1000L
                    val o = obj.optDouble("open", Double.NaN)
                    val h = obj.optDouble("high", Double.NaN)
                    val l = obj.optDouble("low", Double.NaN)
                    val c = obj.optDouble("close", Double.NaN)
                    val v = obj.optDouble("volume", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                    if (tsMs > 0L && o.isFinite() && h.isFinite() && l.isFinite() && c.isFinite()) {
                        parsed += MarketCandle(tsMs, o, h, l, c, v, i < arr.length() - 1)
                    }
                }
                HistoricalFetchResult(
                    candles = MarketDataValidator.sanitizeAndSortCandles(parsed),
                    providerId = providerId,
                    providerName = displayName,
                    latencyMs = System.currentTimeMillis() - startMs
                )
            }
        } catch (ex: IOException) {
            HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Biquote error: ${ex.message}")
        } catch (ex: Exception) {
            HistoricalFetchResult(emptyList(), providerId, displayName, 0L, errorMessage = "Biquote parse error: ${ex.message}")
        }
    }

    override fun fetchLatestQuote(instrument: MarketInstrumentEntity): LiveQuoteTick? {
        val latest = fetchHistoricalCandles(instrument, ChartTimeframe.M1, 2).candles.lastOrNull()
            ?: return null
        val price = latest.close
        if (!price.isFinite() || price <= 0.0) return null
        val halfSpread = when {
            instrument.symbol.startsWith("XAU") -> 0.12
            instrument.symbol.endsWith("JPY") -> 0.008
            price < 10.0 -> 0.00008
            else -> price * 0.00005
        }
        return LiveQuoteTick(
            symbol = instrument.symbol,
            bid = (price - halfSpread).coerceAtLeast(0.00001),
            ask = price + halfSpread,
            lastPrice = price,
            timestampEpochMs = System.currentTimeMillis(),
            providerId = providerId
        )
    }

    companion object {
        const val ID = "BIQUOTE_MT5"
    }
}

fun buildMarketHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(12, TimeUnit.SECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()
