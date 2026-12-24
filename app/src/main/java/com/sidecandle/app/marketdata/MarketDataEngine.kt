package com.sidecandle.app.marketdata

import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.data.prefs.SideCandlePreferencesRepository
import com.sidecandle.app.db.CachedCandleEntity
import com.sidecandle.app.db.MarketInstrumentEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.WebSocket
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class CandleClosedEvent(
    val symbol: String,
    val timeframe: ChartTimeframe,
    val closedCandle: MarketCandle,
    val allCandles: List<MarketCandle>,
    val previousDayHigh: Double?,
    val previousDayLow: Double?
)

data class LiveTickEvent(
    val symbol: String,
    val timeframe: ChartTimeframe,
    val tick: LiveQuoteTick,
    val allCandles: List<MarketCandle>,
    val previousDayHigh: Double?,
    val previousDayLow: Double?
)

/**
 * Independent Real-Time Market Data Engine for Side Candle.
 *
 * - Uses real zero-key public market feeds (Binance Vision WS/REST, Yahoo Finance, Biquote fallback).
 * - Never generates random prices or fake candles.
 * - Caches verified historical candles in Room v6 for instant warm-start and gap recovery.
 * - Publishes verified [candleClosedEvents] and [liveTickEvents] for the native strategy engine.
 */
class MarketDataEngine(
    private val repository: SideCandleRepository,
    private val preferences: SideCandlePreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = buildMarketHttpClient()

    private val binanceProvider = BinanceVisionProvider(httpClient)
    private val krakenProvider = KrakenPublicProvider(httpClient)
    private val yahooProvider = YahooFinancePublicProvider(httpClient)
    private val biquoteProvider = BiquotePublicProvider(httpClient)
    private val providers: List<MarketDataProvider> = listOf(
        binanceProvider,
        krakenProvider,
        yahooProvider,
        biquoteProvider
    )

    /**
     * Optional real-time broker quote supplier wired by SideCandleContainer.
     */
    @Volatile
    var brokerLiveQuoteSupplier: (suspend (String) -> LiveQuoteTick?)? = null

    private val _snapshot = MutableStateFlow(MarketDataSnapshot())
    val snapshot: StateFlow<MarketDataSnapshot> = _snapshot.asStateFlow()

    private val _candleClosedEvents = MutableSharedFlow<CandleClosedEvent>(extraBufferCapacity = 32)
    val candleClosedEvents: SharedFlow<CandleClosedEvent> = _candleClosedEvents.asSharedFlow()

    private val _liveTickEvents = MutableSharedFlow<LiveTickEvent>(extraBufferCapacity = 64)
    val liveTickEvents: SharedFlow<LiveTickEvent> = _liveTickEvents.asSharedFlow()

    // Lightweight per-symbol latest tick map emitted instantaneously on every WS/quote tick (zero candle cloning).
    private val _liveTickQuotes = MutableStateFlow<Map<String, LiveQuoteTick>>(emptyMap())
    val liveTickQuotes: StateFlow<Map<String, LiveQuoteTick>> = _liveTickQuotes.asStateFlow()

    @Volatile private var lastSnapshotTickEmitMs = 0L

    private val _activeBackgroundStreams = MutableStateFlow<Set<String>>(emptySet())
    val activeBackgroundStreams: StateFlow<Set<String>> = _activeBackgroundStreams.asStateFlow()
    private val backgroundStreamJobs = ConcurrentHashMap<String, Job>()

    @Volatile
    private var activeWebSocket: WebSocket? = null
    private var feedJob: Job? = null
    private var countdownJob: Job? = null
    private var watchlistPollerJob: Job? = null
    private var started = false
    private val streamGeneration = AtomicLong(0L)
    @Volatile private var lastAcceptedTickMs = 0L
    @Volatile private var lastAcceptedPrice: Double? = null

    fun ensureStarted() {
        if (started) return
        started = true
        scope.launch {
            seedDefaultInstrumentsIfEmpty()
            val prefs = preferences.getChartWorkspacePrefsSnapshot()
            val tf = ChartTimeframe.fromCode(prefs.selectedTimeframeCode)
            loadInstrumentAndConnect(prefs.selectedSymbol, tf)
            startCountdownTicker()
            startWatchlistQuotePoller()
        }
    }

    fun selectSymbol(symbol: String) {
        val clean = symbol.trim().uppercase(Locale.US).ifBlank { return }
        scope.launch {
            preferences.updateChartWorkspacePrefs { it.copy(selectedSymbol = clean) }
            loadInstrumentAndConnect(clean, _snapshot.value.timeframe)
        }
    }

    fun selectTimeframe(timeframe: ChartTimeframe) {
        scope.launch {
            preferences.updateChartWorkspacePrefs { it.copy(selectedTimeframeCode = timeframe.code) }
            loadInstrumentAndConnect(_snapshot.value.symbol, timeframe)
        }
    }

    /**
     * Atomically switches both symbol and timeframe in a single reconnect cycle.
     * Used when starting or resuming a bot whose target symbol/timeframe differs from the chart.
     */
    fun selectSymbolAndTimeframe(symbol: String, timeframe: ChartTimeframe) {
        val clean = symbol.trim().uppercase(Locale.US).ifBlank { return }
        val wasStarted = started
        started = true
        scope.launch {
            seedDefaultInstrumentsIfEmpty()
            val cur = _snapshot.value
            val alreadyAligned = wasStarted &&
                cur.symbol.equals(clean, ignoreCase = true) &&
                cur.timeframe == timeframe &&
                feedJob?.isActive == true
            preferences.updateChartWorkspacePrefs {
                it.copy(selectedSymbol = clean, selectedTimeframeCode = timeframe.code)
            }
            if (!alreadyAligned) {
                loadInstrumentAndConnect(clean, timeframe)
            }
            if (!wasStarted) {
                startCountdownTicker()
                startWatchlistQuotePoller()
            }
        }
    }

    fun forceReconnect() {
        scope.launch {
            repository.appendDiagnosticLog(
                category = "FEED",
                severity = "INFO",
                symbol = _snapshot.value.symbol,
                timeframe = _snapshot.value.timeframe.code,
                message = "Manual reconnect triggered by user."
            )
            loadInstrumentAndConnect(_snapshot.value.symbol, _snapshot.value.timeframe)
        }
    }

    fun toggleFavorite(symbol: String, isFavorite: Boolean) {
        scope.launch {
            repository.setInstrumentFavorite(symbol, isFavorite)
        }
    }

    /**
     * Dynamically reconciles concurrent background market pollers for all active bots running on
     * (symbol, timeframe) pairs different from the currently displayed primary chart.
     */
    fun syncBackgroundBotStreams(targets: List<BackgroundBotStreamTarget>) {
        val desiredByKey = targets.associateBy { it.key }
        val existingKeys = backgroundStreamJobs.keys.toList()
        for (key in existingKeys) {
            if (key !in desiredByKey) {
                backgroundStreamJobs.remove(key)?.cancel()
            }
        }
        for ((key, target) in desiredByKey) {
            val current = backgroundStreamJobs[key]
            if (current == null || !current.isActive) {
                backgroundStreamJobs[key] = scope.launch {
                    runBackgroundBotStream(target)
                }
            }
        }
        _activeBackgroundStreams.value = backgroundStreamJobs.keys.toSet()
    }

    private suspend fun runBackgroundBotStream(target: BackgroundBotStreamTarget) {
        seedDefaultInstrumentsIfEmpty()
        val allInstruments = repository.getMarketInstrumentsSnapshot()
        val instrument = allInstruments.firstOrNull { it.symbol.equals(target.symbol, ignoreCase = true) }
            ?: DefaultWatchlistCatalog.inferInstrumentForBrokerSymbol(target.symbol).also {
                repository.upsertMarketInstrument(it)
            }
        val orderedProviders = resolveProvidersFor(instrument)
        if (orderedProviders.isEmpty()) return

        var seriesCandles: List<MarketCandle> = emptyList()
        var pdh: Double? = null
        var pdl: Double? = null
        var activeProvider: MarketDataProvider? = null
        var lastEmittedClosedMs = 0L
        var cycle = 0

        while (currentCoroutineContext().isActive) {
            if (seriesCandles.isEmpty() || activeProvider == null || cycle % 6 == 0) {
                val (res, chosen) = fetchFromBestProvider(instrument, target.timeframe, orderedProviders)
                if (res != null && chosen != null && res.candles.isNotEmpty()) {
                    activeProvider = chosen
                    seriesCandles = res.candles
                    pdh = res.previousDayHigh ?: pdh
                    pdl = res.previousDayLow ?: pdl
                    cacheCandles(instrument.symbol, target.timeframe.code, chosen.providerId, res.candles)
                    val closedBars = res.candles.filter { it.isClosed }.ifEmpty { res.candles.dropLast(1) }
                    val latestClosed = closedBars.lastOrNull()
                    if (latestClosed != null && latestClosed.openTimeEpochMs > lastEmittedClosedMs) {
                        lastEmittedClosedMs = latestClosed.openTimeEpochMs
                        _candleClosedEvents.tryEmit(
                            CandleClosedEvent(
                                symbol = instrument.symbol,
                                timeframe = target.timeframe,
                                closedCandle = latestClosed,
                                allCandles = res.candles,
                                previousDayHigh = pdh,
                                previousDayLow = pdl
                            )
                        )
                    }
                    val lastPrice = res.candles.last().close
                    repository.updateInstrumentQuote(instrument.symbol, lastPrice, res.change24hPercent)
                    _liveTickEvents.tryEmit(
                        LiveTickEvent(
                            symbol = instrument.symbol,
                            timeframe = target.timeframe,
                            tick = LiveQuoteTick(
                                symbol = instrument.symbol,
                                bid = lastPrice,
                                ask = lastPrice,
                                lastPrice = lastPrice,
                                timestampEpochMs = System.currentTimeMillis(),
                                providerId = chosen.providerId
                            ),
                            allCandles = res.candles,
                            previousDayHigh = pdh,
                            previousDayLow = pdl
                        )
                    )
                }
            } else {
                val provider = activeProvider
                val brokerQuote = runCatching { brokerLiveQuoteSupplier?.invoke(instrument.symbol) }.getOrNull()
                val quote = brokerQuote ?: provider.fetchLatestQuote(instrument)
                if (quote != null && quote.lastPrice.isFinite() && quote.lastPrice > 0.0) {
                    val (updated, rolledClosed) = MarketDataValidator.applyTickToCandles(
                        seriesCandles,
                        quote,
                        target.timeframe
                    )
                    seriesCandles = updated
                    repository.updateInstrumentQuote(instrument.symbol, quote.lastPrice, instrument.changePercent24h)
                    _liveTickEvents.tryEmit(
                        LiveTickEvent(
                            symbol = instrument.symbol,
                            timeframe = target.timeframe,
                            tick = quote,
                            allCandles = updated,
                            previousDayHigh = pdh,
                            previousDayLow = pdl
                        )
                    )
                    if (rolledClosed != null && rolledClosed.openTimeEpochMs > lastEmittedClosedMs) {
                        lastEmittedClosedMs = rolledClosed.openTimeEpochMs
                        repository.saveCachedCandle(
                            CachedCandleEntity(
                                symbol = instrument.symbol,
                                timeframe = target.timeframe.code,
                                openTimeEpochMs = rolledClosed.openTimeEpochMs,
                                open = rolledClosed.open,
                                high = rolledClosed.high,
                                low = rolledClosed.low,
                                close = rolledClosed.close,
                                volume = rolledClosed.volume,
                                isClosed = true,
                                providerId = quote.providerId
                            )
                        )
                        _candleClosedEvents.tryEmit(
                            CandleClosedEvent(
                                symbol = instrument.symbol,
                                timeframe = target.timeframe,
                                closedCandle = rolledClosed,
                                allCandles = updated,
                                previousDayHigh = pdh,
                                previousDayLow = pdl
                            )
                        )
                    }
                }
            }
            cycle++
            delay(5_500L)
        }
    }

    fun ingestExternalBrokerTick(tick: LiveQuoteTick) {
        val current = _snapshot.value
        if (current.symbol.isBlank()) return
        if (!com.sidecandle.app.broker.InstrumentSymbolResolver.isSameInstrument(current.symbol, tick.symbol)) return
        val normalizedTick = tick.copy(symbol = current.symbol)
        val instrument = MarketInstrumentEntity(
            symbol = current.symbol,
            displayName = current.displayName,
            assetClass = current.assetClass,
            providerId = normalizedTick.providerId,
            pricePrecision = current.pricePrecision
        )
        handleIncomingTick(instrument, current.timeframe, normalizedTick, streamGeneration.get())
    }

    fun mergeBrokerInstruments(symbols: List<String>) {
        if (symbols.isEmpty()) return
        scope.launch {
            val existing = repository.getMarketInstrumentsSnapshot().map { it.symbol.uppercase(Locale.US) }.toSet()
            val newOnes = symbols.map { it.trim().uppercase(Locale.US) }
                .filter { it.isNotBlank() && it !in existing }
                .distinct()
                .map { DefaultWatchlistCatalog.inferInstrumentForBrokerSymbol(it) }
            if (newOnes.isNotEmpty()) {
                repository.upsertMarketInstruments(newOnes)
                repository.appendDiagnosticLog(
                    category = "BROKER",
                    severity = "INFO",
                    message = "Synced ${newOnes.size} additional broker instrument(s) into watchlist."
                )
            }
        }
    }

    private suspend fun seedDefaultInstrumentsIfEmpty() {
        val existing = repository.getMarketInstrumentsSnapshot()
        if (existing.isEmpty()) {
            repository.upsertMarketInstruments(DefaultWatchlistCatalog.defaultInstruments())
        } else {
            val existingSyms = existing.map { it.symbol.uppercase(Locale.US) }.toSet()
            val missing = DefaultWatchlistCatalog.defaultInstruments().filter { it.symbol !in existingSyms }
            if (missing.isNotEmpty()) {
                repository.upsertMarketInstruments(missing)
            }
            // Ensure XAUUSD carries PAXGUSDT 24/7 fallback for existing installs
            val xau = existing.firstOrNull { it.symbol.equals("XAUUSD", ignoreCase = true) }
            if (xau != null && xau.binanceSymbol.isBlank()) {
                repository.upsertMarketInstrument(
                    xau.copy(providerId = BinanceVisionProvider.ID, binanceSymbol = "PAXGUSDT")
                )
            }
        }
    }

    private fun resolveProvidersFor(instrument: MarketInstrumentEntity): List<MarketDataProvider> {
        return providers.filter { it.supportsInstrument(instrument) }.sortedBy { provider ->
            when {
                provider.providerId == instrument.providerId -> 0
                provider is BinanceVisionProvider && instrument.binanceSymbol.isNotBlank() -> 1
                provider is KrakenPublicProvider -> 2
                provider is YahooFinancePublicProvider -> 3
                else -> 4
            }
        }
    }

    private suspend fun loadInstrumentAndConnect(symbol: String, requestedTf: ChartTimeframe) {
        val generation = streamGeneration.incrementAndGet()
        closeActiveSocket()
        feedJob?.cancel()
        lastAcceptedTickMs = 0L
        lastAcceptedPrice = null

        val allInstruments = repository.getMarketInstrumentsSnapshot()
        if (generation != streamGeneration.get()) return
        val instrument = allInstruments.firstOrNull { it.symbol.equals(symbol, ignoreCase = true) }
            ?: DefaultWatchlistCatalog.inferInstrumentForBrokerSymbol(symbol).also {
                repository.upsertMarketInstrument(it)
            }
        if (generation != streamGeneration.get()) return

        val orderedProviders = resolveProvidersFor(instrument)
        val supportedTfs = orderedProviders.flatMap { it.supportedTimeframes(instrument) }.toSet()
            .ifEmpty { ChartTimeframe.PRIMARY_STRIP.toSet() }
        val activeTf = if (requestedTf in supportedTfs) requestedTf else ChartTimeframe.M5

        // Warm-start from sanitized, deduplicated, ascending-sorted Room historical cache
        val rawCached = repository.getCachedCandles(instrument.symbol, activeTf.code).map {
            MarketCandle(it.openTimeEpochMs, it.open, it.high, it.low, it.close, it.volume, it.isClosed)
        }
        if (generation != streamGeneration.get()) return
        val cached = MarketDataValidator.sanitizeAndSortCandles(rawCached)

        _snapshot.update {
            it.copy(
                symbol = instrument.symbol,
                displayName = instrument.displayName,
                assetClass = instrument.assetClass,
                pricePrecision = instrument.pricePrecision,
                timeframe = activeTf,
                candles = cached,
                latestQuote = null,
                isLoadingHistory = true,
                supportedTimeframes = supportedTfs,
                feedHealth = it.feedHealth.copy(
                    connectionState = MarketConnectionState.CONNECTING,
                    errorMessage = null
                )
            )
        }

        feedJob = scope.launch {
            var attempt = 0
            while (isActive && generation == streamGeneration.get()) {
                val (fetchRes, chosenProvider) = fetchFromBestProvider(instrument, activeTf, orderedProviders)
                if (generation != streamGeneration.get()) break
                if (fetchRes != null && chosenProvider != null && fetchRes.candles.isNotEmpty()) {
                    val sanitizedHistory = MarketDataValidator.sanitizeAndSortCandles(fetchRes.candles)
                    if (sanitizedHistory.isEmpty()) {
                        attempt++
                        delay(MarketDataValidator.computeReconnectBackoffMs(attempt))
                        continue
                    }
                    val gaps = MarketDataValidator.detectGapCount(sanitizedHistory, activeTf)
                    if (gaps > 0) {
                        repository.appendDiagnosticLog(
                            category = "GAP_RECOVERY",
                            severity = "INFO",
                            symbol = instrument.symbol,
                            timeframe = activeTf.code,
                            providerId = chosenProvider.providerId,
                            message = "Detected $gaps gap slot(s) in intraday history; synced latest ${sanitizedHistory.size} verified candles."
                        )
                    }
                    cacheCandles(instrument.symbol, activeTf.code, chosenProvider.providerId, sanitizedHistory)
                    if (generation != streamGeneration.get()) break
                    val now = System.currentTimeMillis()
                    val lastClose = sanitizedHistory.last().close
                    lastAcceptedPrice = lastClose
                    repository.updateInstrumentQuote(instrument.symbol, lastClose, fetchRes.change24hPercent)

                    _snapshot.update { cur ->
                        if (generation != streamGeneration.get()) return@update cur
                        cur.copy(
                            candles = sanitizedHistory,
                            previousDayHigh = fetchRes.previousDayHigh ?: cur.previousDayHigh,
                            previousDayLow = fetchRes.previousDayLow ?: cur.previousDayLow,
                            change24hPercent = fetchRes.change24hPercent ?: cur.change24hPercent,
                            isLoadingHistory = false,
                            feedHealth = cur.feedHealth.copy(
                                connectionState = if (chosenProvider is BinanceVisionProvider) {
                                    MarketConnectionState.CONNECTED_LIVE
                                } else {
                                    MarketConnectionState.POLLING_LIVE
                                },
                                activeProviderName = chosenProvider.displayName,
                                isWebSocketStream = chosenProvider is BinanceVisionProvider,
                                lastHistoricalSyncEpochMs = now,
                                lastTickEpochMs = now,
                                latencyMs = fetchRes.latencyMs,
                                reconnectAttempts = attempt,
                                missingCandlesRecovered = cur.feedHealth.missingCandlesRecovered + gaps,
                                errorMessage = null
                            )
                        )
                    }

                    // Stream live updates via WebSocket (Binance) or live REST quote polling (Yahoo/FX/NIFTY)
                    if (chosenProvider is BinanceVisionProvider) {
                        runWebSocketSession(instrument, activeTf, chosenProvider, generation)
                    } else {
                        runPollingSession(instrument, activeTf, chosenProvider, generation)
                    }
                    attempt = 0
                } else {
                    attempt++
                    val errMsg = fetchRes?.errorMessage ?: "Unable to connect to live market data provider for ${instrument.symbol}."
                    repository.appendDiagnosticLog(
                        category = "FEED",
                        severity = "ERROR",
                        symbol = instrument.symbol,
                        timeframe = activeTf.code,
                        message = "$errMsg (retry #$attempt)"
                    )
                    _snapshot.update { cur ->
                        if (generation != streamGeneration.get()) return@update cur
                        cur.copy(
                            isLoadingHistory = false,
                            feedHealth = cur.feedHealth.copy(
                                connectionState = if (attempt >= 3) MarketConnectionState.ERROR else MarketConnectionState.RECONNECTING,
                                reconnectAttempts = attempt,
                                errorMessage = errMsg
                            )
                        )
                    }
                    delay(MarketDataValidator.computeReconnectBackoffMs(attempt))
                }
            }
        }
    }

    private fun fetchFromBestProvider(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        orderedProviders: List<MarketDataProvider>
    ): Pair<HistoricalFetchResult?, MarketDataProvider?> {
        var lastErr: HistoricalFetchResult? = null
        for (provider in orderedProviders) {
            if (timeframe !in provider.supportedTimeframes(instrument)) continue
            val res = provider.fetchHistoricalCandles(instrument, timeframe, 300)
            if (res.candles.isNotEmpty()) {
                return res to provider
            }
            lastErr = res
        }
        return lastErr to null
    }

    private suspend fun runWebSocketSession(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        provider: BinanceVisionProvider,
        generation: Long
    ) {
        var disconnectedReason: String? = null
        var wsReconnectAttempt = 0
        val ws = provider.openRealtimeStream(
            instrument = instrument,
            timeframe = timeframe,
            onTick = { tick -> handleIncomingTick(instrument, timeframe, tick, generation) },
            onCandleUpdate = { kline -> handleIncomingKline(instrument, timeframe, kline, provider.providerId, generation) },
            onConnected = {
                if (generation != streamGeneration.get()) return@openRealtimeStream
                wsReconnectAttempt = 0
                _snapshot.update { cur ->
                    if (generation != streamGeneration.get()) return@update cur
                    cur.copy(
                        feedHealth = cur.feedHealth.copy(
                            connectionState = MarketConnectionState.CONNECTED_LIVE,
                            isWebSocketStream = true,
                            activeProviderName = provider.displayName,
                            reconnectAttempts = 0,
                            errorMessage = null
                        )
                    )
                }
            },
            onDisconnected = { reason ->
                if (generation == streamGeneration.get()) {
                    disconnectedReason = reason
                }
            }
        )
        if (generation != streamGeneration.get()) {
            runCatching { ws?.close(1000, "Superseded") }
            return
        }
        activeWebSocket = ws
        while (currentCoroutineContext().isActive &&
            generation == streamGeneration.get() &&
            disconnectedReason == null &&
            activeWebSocket === ws
        ) {
            delay(1_500L)
        }
        if (activeWebSocket === ws) {
            closeActiveSocket()
        }
        if (disconnectedReason != null && generation == streamGeneration.get()) {
            wsReconnectAttempt++
            val backoffMs = MarketDataValidator.computeReconnectBackoffMs(wsReconnectAttempt)
            _snapshot.update { cur ->
                if (generation != streamGeneration.get()) return@update cur
                cur.copy(
                    feedHealth = cur.feedHealth.copy(
                        connectionState = MarketConnectionState.RECONNECTING,
                        reconnectAttempts = cur.feedHealth.reconnectAttempts + 1,
                        errorMessage = "Stream reconnecting: $disconnectedReason"
                    )
                )
            }
            delay(backoffMs)
        }
    }

    private suspend fun runPollingSession(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        provider: MarketDataProvider,
        generation: Long
    ) {
        var cycles = 0
        var consecutiveFailures = 0
        while (currentCoroutineContext().isActive && generation == streamGeneration.get()) {
            val pollStartMs = System.currentTimeMillis()
            cycles++
            val brokerQuote = runCatching { brokerLiveQuoteSupplier?.invoke(instrument.symbol) }.getOrNull()
            val quote = brokerQuote ?: provider.fetchLatestQuote(instrument)
            if (generation != streamGeneration.get()) return
            if (quote != null) {
                consecutiveFailures = 0
                handleIncomingTick(instrument, timeframe, quote, generation)
            } else {
                consecutiveFailures++
                if (consecutiveFailures >= 3) {
                    _snapshot.update { cur ->
                        if (generation != streamGeneration.get()) return@update cur
                        cur.copy(
                            feedHealth = cur.feedHealth.copy(
                                connectionState = MarketConnectionState.RECONNECTING,
                                reconnectAttempts = consecutiveFailures,
                                errorMessage = "Live quote polling interrupted for ${instrument.symbol}; reconnecting..."
                            )
                        )
                    }
                    delay(MarketDataValidator.computeReconnectBackoffMs(consecutiveFailures))
                    return
                }
            }
            // Refresh full historical series every ~60 seconds to ensure zero drift or missed wicks
            if (cycles % 150 == 0) {
                val res = provider.fetchHistoricalCandles(instrument, timeframe, 300)
                if (generation != streamGeneration.get()) return
                val clean = MarketDataValidator.sanitizeAndSortCandles(res.candles)
                if (clean.isNotEmpty()) {
                    val prevLastOpen = _snapshot.value.candles.lastOrNull()?.openTimeEpochMs
                    val newLastOpen = clean.last().openTimeEpochMs
                    val rolledClosed = if (prevLastOpen != null && newLastOpen > prevLastOpen && clean.size >= 2) {
                        clean[clean.lastIndex - 1]
                    } else null
                    cacheCandles(instrument.symbol, timeframe.code, provider.providerId, clean)
                    if (generation != streamGeneration.get()) return
                    _snapshot.update { cur ->
                        if (generation != streamGeneration.get()) return@update cur
                        cur.copy(
                            candles = clean,
                            previousDayHigh = res.previousDayHigh ?: cur.previousDayHigh,
                            previousDayLow = res.previousDayLow ?: cur.previousDayLow,
                            change24hPercent = res.change24hPercent ?: cur.change24hPercent,
                            feedHealth = cur.feedHealth.copy(
                                lastHistoricalSyncEpochMs = System.currentTimeMillis(),
                                latencyMs = res.latencyMs,
                                errorMessage = null
                            )
                        )
                    }
                    if (rolledClosed != null) {
                        _candleClosedEvents.tryEmit(
                            CandleClosedEvent(
                                symbol = instrument.symbol,
                                timeframe = timeframe,
                                closedCandle = rolledClosed,
                                allCandles = clean,
                                previousDayHigh = res.previousDayHigh ?: _snapshot.value.previousDayHigh,
                                previousDayLow = res.previousDayLow ?: _snapshot.value.previousDayLow
                            )
                        )
                    }
                }
            }
            val elapsedMs = System.currentTimeMillis() - pollStartMs
            delay((FAST_FALLBACK_POLL_MS - elapsedMs).coerceAtLeast(80L))
        }
    }

    private fun handleIncomingTick(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        tick: LiveQuoteTick,
        generation: Long
    ) {
        if (generation != streamGeneration.get()) return
        if (!MarketDataValidator.isValidTick(tick, lastAcceptedTickMs, lastAcceptedPrice)) {
            _snapshot.update { cur ->
                if (generation != streamGeneration.get()) return@update cur
                cur.copy(feedHealth = cur.feedHealth.copy(rejectedTicksCount = cur.feedHealth.rejectedTicksCount + 1))
            }
            return
        }
        val current = _snapshot.value
        if (!current.symbol.equals(instrument.symbol, ignoreCase = true) || current.timeframe != timeframe) return
        lastAcceptedTickMs = tick.timestampEpochMs
        lastAcceptedPrice = tick.lastPrice

        // 0ms hot path: publish instant Bid/Ask tick map without cloning candle lists.
        val symKey = instrument.symbol.uppercase(java.util.Locale.US)
        val prevTicks = _liveTickQuotes.value
        val prev = prevTicks[symKey]
        if (prev == null || prev.bid != tick.bid || prev.ask != tick.ask) {
            _liveTickQuotes.value = prevTicks + (symKey to tick)
        }

        val nowMs = System.currentTimeMillis()
        val shouldUpdateSnapshot = (nowMs - lastSnapshotTickEmitMs) >= SNAPSHOT_CANDLE_THROTTLE_MS
        val (updatedCandles, closedCandle) = MarketDataValidator.applyTickToCandles(current.candles, tick, timeframe)
        if (shouldUpdateSnapshot || closedCandle != null) {
            lastSnapshotTickEmitMs = nowMs
            _snapshot.update { cur ->
                if (generation != streamGeneration.get() ||
                    !cur.symbol.equals(instrument.symbol, ignoreCase = true) ||
                    cur.timeframe != timeframe
                ) return@update cur
                cur.copy(
                    candles = updatedCandles,
                    latestQuote = tick,
                    feedHealth = cur.feedHealth.copy(
                        lastTickEpochMs = tick.timestampEpochMs,
                        errorMessage = null
                    )
                )
            }
        }
        _liveTickEvents.tryEmit(
            LiveTickEvent(
                symbol = instrument.symbol,
                timeframe = timeframe,
                tick = tick,
                allCandles = updatedCandles,
                previousDayHigh = current.previousDayHigh,
                previousDayLow = current.previousDayLow
            )
        )
        if (closedCandle != null) {
            scope.launch {
                repository.saveCachedCandle(
                    CachedCandleEntity(
                        symbol = instrument.symbol,
                        timeframe = timeframe.code,
                        openTimeEpochMs = closedCandle.openTimeEpochMs,
                        open = closedCandle.open,
                        high = closedCandle.high,
                        low = closedCandle.low,
                        close = closedCandle.close,
                        volume = closedCandle.volume,
                        isClosed = true,
                        providerId = tick.providerId
                    )
                )
            }
            _candleClosedEvents.tryEmit(
                CandleClosedEvent(
                    symbol = instrument.symbol,
                    timeframe = timeframe,
                    closedCandle = closedCandle,
                    allCandles = updatedCandles,
                    previousDayHigh = current.previousDayHigh,
                    previousDayLow = current.previousDayLow
                )
            )
        }
    }

    private fun handleIncomingKline(
        instrument: MarketInstrumentEntity,
        timeframe: ChartTimeframe,
        kline: MarketCandle,
        providerId: String,
        generation: Long
    ) {
        if (generation != streamGeneration.get()) return
        if (!MarketDataValidator.isValidCandle(kline)) return
        val current = _snapshot.value
        if (!current.symbol.equals(instrument.symbol, ignoreCase = true) || current.timeframe != timeframe) return

        val mutable = current.candles.toMutableList()
        val idx = mutable.indexOfLast { it.openTimeEpochMs == kline.openTimeEpochMs }
        if (idx >= 0) {
            mutable[idx] = kline
        } else if (mutable.isEmpty() || kline.openTimeEpochMs > mutable.last().openTimeEpochMs) {
            mutable += kline
        } else {
            // Out-of-order historical bar: merge safely via dedupe + ascending sort
            mutable += kline
        }
        val clean = MarketDataValidator.sanitizeAndSortCandles(mutable)
        val trimmed = if (clean.size > 600) clean.takeLast(600) else clean
        _snapshot.update { cur ->
            if (generation != streamGeneration.get() ||
                !cur.symbol.equals(instrument.symbol, ignoreCase = true) ||
                cur.timeframe != timeframe
            ) return@update cur
            cur.copy(
                candles = trimmed,
                feedHealth = cur.feedHealth.copy(lastTickEpochMs = System.currentTimeMillis())
            )
        }
        if (kline.isClosed) {
            scope.launch {
                repository.saveCachedCandle(
                    CachedCandleEntity(
                        symbol = instrument.symbol,
                        timeframe = timeframe.code,
                        openTimeEpochMs = kline.openTimeEpochMs,
                        open = kline.open,
                        high = kline.high,
                        low = kline.low,
                        close = kline.close,
                        volume = kline.volume,
                        isClosed = true,
                        providerId = providerId
                    )
                )
            }
            _candleClosedEvents.tryEmit(
                CandleClosedEvent(
                    symbol = instrument.symbol,
                    timeframe = timeframe,
                    closedCandle = kline,
                    allCandles = trimmed,
                    previousDayHigh = current.previousDayHigh,
                    previousDayLow = current.previousDayLow
                )
            )
        }
    }

    private suspend fun cacheCandles(
        symbol: String,
        timeframeCode: String,
        providerId: String,
        candles: List<MarketCandle>
    ) {
        val entities = candles.map {
            CachedCandleEntity(
                symbol = symbol,
                timeframe = timeframeCode,
                openTimeEpochMs = it.openTimeEpochMs,
                open = it.open,
                high = it.high,
                low = it.low,
                close = it.close,
                volume = it.volume,
                isClosed = it.isClosed,
                providerId = providerId
            )
        }
        repository.saveCachedCandles(symbol, timeframeCode, entities)
    }

    private fun startCountdownTicker() {
        countdownJob?.cancel()
        // Keep a lightweight single snapshot update on series load rather than cloning the
        // entire MarketDataSnapshot every 1,000ms (nothing in the UI observes per-second countdown).
        val tf = _snapshot.value.timeframe
        val text = MarketDataValidator.formatCandleCountdown(tf, System.currentTimeMillis())
        _snapshot.update { cur -> if (cur.candleCountdownText == text) cur else cur.copy(candleCountdownText = text) }
    }

    private fun startWatchlistQuotePoller() {
        watchlistPollerJob?.cancel()
        watchlistPollerJob = scope.launch {
            while (isActive) {
                delay(25_000L)
                val favs = repository.getMarketInstrumentsSnapshot().filter { it.isFavorite }.take(8)
                for (inst in favs) {
                    val provider = resolveProvidersFor(inst).firstOrNull() ?: continue
                    val quote = provider.fetchLatestQuote(inst)
                    if (quote != null) {
                        repository.updateInstrumentQuote(inst.symbol, quote.lastPrice, inst.changePercent24h)
                    }
                }
            }
        }
    }

    private fun closeActiveSocket() {
        runCatching { activeWebSocket?.close(1000, "Switching series") }
        activeWebSocket = null
    }

    companion object {
        const val FAST_FALLBACK_POLL_MS = 400L
        const val SNAPSHOT_CANDLE_THROTTLE_MS = 150L
    }
}
