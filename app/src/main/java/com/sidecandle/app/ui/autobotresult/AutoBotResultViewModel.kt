package com.sidecandle.app.ui.autobotresult

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * UI state for [AutoBotResultScreen].
 */
data class AutoBotResultUiState(
    val isLoading: Boolean = true,
    val source: BotResultSource = BotResultSource.DEMO,
    val hasLiveSource: Boolean = false,
    val allBots: List<Bot> = emptyList(),
    val filteredBots: List<Bot> = emptyList(),
    val selectedFilter: BotResultFilter = BotResultFilter.ALL,
    val selectedBot: Bot? = null,
    val totalProfitLossUsd: Double = 0.0
)

/**
 * Lightweight ViewModel backed by [BotRepository] exposing a single [StateFlow] for the
 * bot list, active source (Live Bots vs Demo), active filter (All / Profit / Loss),
 * and currently selected bot.
 */
class AutoBotResultViewModel(
    private val repository: BotRepository = FakeBotRepository(),
    private val liveRepository: BotRepository? = null,
    initialSource: BotResultSource = if (liveRepository != null) BotResultSource.LIVE else BotResultSource.DEMO
) : ViewModel() {

    private val isLoadingFlow = MutableStateFlow(true)
    private val sourceFlow = MutableStateFlow(
        if (liveRepository != null) initialSource else BotResultSource.DEMO
    )
    private val selectedFilterFlow = MutableStateFlow(BotResultFilter.ALL)
    private val selectedBotIdFlow = MutableStateFlow<String?>(null)

    private val liveBotsFlow: StateFlow<List<Bot>> =
        liveRepository?.bots ?: MutableStateFlow(emptyList())

    val uiState: StateFlow<AutoBotResultUiState> = combine(
        isLoadingFlow,
        sourceFlow,
        liveBotsFlow,
        repository.bots,
        selectedFilterFlow,
        selectedBotIdFlow
    ) { values ->
        val isLoading = values[0] as Boolean
        val source = values[1] as BotResultSource
        @Suppress("UNCHECKED_CAST")
        val liveBots = values[2] as List<Bot>
        @Suppress("UNCHECKED_CAST")
        val demoBots = values[3] as List<Bot>
        val filter = values[4] as BotResultFilter
        val selectedId = values[5] as String?

        val activeBots = if (source == BotResultSource.LIVE && liveRepository != null) {
            liveBots
        } else {
            demoBots
        }
        val filtered = when (filter) {
            BotResultFilter.ALL -> activeBots
            BotResultFilter.PROFIT -> activeBots.filter { it.totalProfitLoss >= 0.0 }
            BotResultFilter.LOSS -> activeBots.filter { it.totalProfitLoss < 0.0 }
        }
        AutoBotResultUiState(
            isLoading = isLoading,
            source = source,
            hasLiveSource = liveRepository != null,
            allBots = activeBots,
            filteredBots = filtered,
            selectedFilter = filter,
            selectedBot = activeBots.firstOrNull { it.id == selectedId },
            totalProfitLossUsd = activeBots.sumOf { it.totalProfitLoss }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AutoBotResultUiState(
            isLoading = true,
            source = sourceFlow.value,
            hasLiveSource = liveRepository != null
        )
    )

    init {
        loadBots()
    }

    private fun activeRepository(): BotRepository =
        if (sourceFlow.value == BotResultSource.LIVE && liveRepository != null) liveRepository else repository

    fun loadBots() {
        viewModelScope.launch {
            isLoadingFlow.value = true
            liveRepository?.loadBots()
            repository.loadBots()
            isLoadingFlow.value = false
        }
    }

    fun selectSource(source: BotResultSource) {
        if (source == BotResultSource.LIVE && liveRepository == null) return
        sourceFlow.value = source
        selectedBotIdFlow.value = null
    }

    fun selectFilter(filter: BotResultFilter) {
        selectedFilterFlow.value = filter
    }

    fun selectBot(botId: String) {
        selectedBotIdFlow.value = botId
    }

    fun dismissBotDetail() {
        selectedBotIdFlow.value = null
    }

    fun confirmToggleBotRunning(botId: String) {
        val repo = activeRepository()
        val current = repo.bots.value.firstOrNull { it.id == botId } ?: return
        viewModelScope.launch {
            repo.setBotRunning(botId = botId, running = !current.isRunning)
        }
    }

    fun saveBotSettings(botId: String, lotSize: Double, maxDailyLoss: Double) {
        val repo = activeRepository()
        val safeLot = lotSize.coerceIn(0.01, 100.0)
        val safeLoss = maxDailyLoss.coerceIn(10.0, 100_000.0)
        viewModelScope.launch {
            repo.updateBotSettings(botId = botId, lotSize = safeLot, maxDailyLoss = safeLoss)
        }
    }

    fun saveBotRiskSettings(
        botId: String,
        lotSize: Double,
        maxDailyLoss: Double,
        trailingStopPoints: Double,
        breakevenTriggerPoints: Double,
        breakevenOffsetPoints: Double,
        notifyOnTradeFill: Boolean
    ) {
        val repo = activeRepository()
        val safeLot = lotSize.coerceIn(0.01, 100.0)
        val safeLoss = maxDailyLoss.coerceIn(10.0, 100_000.0)
        val safeTrail = trailingStopPoints.coerceIn(0.0, 50_000.0)
        val safeBeTrig = breakevenTriggerPoints.coerceIn(0.0, 50_000.0)
        val safeBeOffset = breakevenOffsetPoints.coerceIn(0.0, 5_000.0)
        viewModelScope.launch {
            repo.updateBotRiskSettings(
                botId = botId,
                lotSize = safeLot,
                maxDailyLoss = safeLoss,
                trailingStopPoints = safeTrail,
                breakevenTriggerPoints = safeBeTrig,
                breakevenOffsetPoints = safeBeOffset,
                notifyOnTradeFill = notifyOnTradeFill
            )
        }
    }
}
