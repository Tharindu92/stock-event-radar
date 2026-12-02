package com.eventradar.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eventradar.data.Holding
import com.eventradar.data.Prediction
import com.eventradar.data.RadarItem
import com.eventradar.data.Repository
import com.eventradar.data.T212Settings
import com.eventradar.work.Notifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val items: List<RadarItem> = emptyList(),
    val lastRefreshMillis: Long = 0L,
    val loading: Boolean = false,
    val warnings: List<String> = emptyList(),
    val watchlist: Set<String> = emptySet(),
    val holdings: List<Holding> = emptyList(),
    val t212: T212Settings = T212Settings("", "", false),
    val message: String? = null,
    val predictions: List<Prediction> = emptyList(),
    val claudeConfigured: Boolean = false,
    /** Last 4 characters of the saved key, so you can see which key is stored without showing it. */
    val claudeKeyHint: String = "",
    val backgroundGuesses: Boolean = true,
    /** Claude usage per month, newest first. */
    val usage: List<com.eventradar.data.MonthUsage> = emptyList(),
    val lastBackgroundRun: String = "",
    /** Notifications the app sent, newest first (the bell in the top bar). */
    val inbox: List<com.eventradar.data.InboxEntry> = emptyList(),
    /** Big moves of your stocks that weren't earnings reactions, newest first. */
    val bigMoves: List<com.eventradar.data.BigMove> = emptyList(),
    /** Prices loaded for charts in the AI record, by symbol. */
    val charts: Map<String, List<com.eventradar.data.DailyClose>> = emptyMap(),
    val explore: List<RadarItem> = emptyList(),
    val exploreRefreshMillis: Long = 0,
    val exploreLoading: Boolean = false,
) {
    /** The guesses for this report, final first, then the early one. */
    fun predictionsFor(item: RadarItem): List<Prediction> =
        predictions.filter { it.symbol == item.event.symbol && it.reportDate == item.event.date }
            .sortedBy { it.early }
}

class RadarViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val store = repo.store

    private val _state = MutableStateFlow(
        UiState(
            items = store.lastItems,
            lastRefreshMillis = store.lastRefreshMillis,
            watchlist = store.watchlist,
            holdings = store.portfolioHoldings,
            t212 = store.t212,
            predictions = store.predictions,
            claudeConfigured = store.claudeKey.isNotBlank(),
            claudeKeyHint = store.claudeKey.takeLast(4),
            backgroundGuesses = store.backgroundGuesses,
            usage = store.usage,
            lastBackgroundRun = store.lastBackgroundRun,
            inbox = store.inbox,
            bigMoves = store.bigMoves,
            explore = store.exploreItems,
            exploreRefreshMillis = store.exploreRefreshMillis,
        )
    )
    val state: StateFlow<UiState> = _state

    /**
     * Called whenever the app comes to the foreground. Refreshes when the data is older than
     * 1 hour, or when saved cards come from an older app version without per-report history.
     */
    /** Picks up what the hourly check saved while the app was closed (new guesses, notifications). */
    fun reloadSaved() = _state.update {
        it.copy(
            predictions = store.predictions, inbox = store.inbox, usage = store.usage,
            lastBackgroundRun = store.lastBackgroundRun, bigMoves = store.bigMoves,
        )
    }

    fun markInboxRead() {
        store.inbox = com.eventradar.data.Inbox.markAllRead(store.inbox)
        _state.update { it.copy(inbox = store.inbox) }
    }

    fun refreshIfStale() {
        reloadSaved()
        val old = System.currentTimeMillis() - store.lastRefreshMillis > 3600_000L
        val missingHistory = _state.value.items.any { it.stats != null && it.stats.history.isEmpty() }
        if (old || missingHistory) refresh()
    }

    fun refresh(notify: Boolean = false) {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, message = null) }
        viewModelScope.launch {
            try {
                // "Check now" does what the hourly check does, including background guesses.
                val result = repo.refresh(background = notify)
                if (notify) Notifier.notifyUpcoming(getApplication(), store, result.items, force = true)
                Notifier.notifyEvents(getApplication(), store, result.items, post = notify)
                _state.update {
                    it.copy(
                        items = result.items,
                        warnings = result.warnings,
                        usage = store.usage,
                        lastBackgroundRun = store.lastBackgroundRun,
                        inbox = store.inbox,
                        bigMoves = store.bigMoves,
                        lastRefreshMillis = store.lastRefreshMillis,
                        holdings = store.portfolioHoldings,
                        predictions = store.predictions,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(warnings = listOf("Refresh failed: ${e.message}")) }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    /** Explore tab: loads when opened if older than 3 hours, or on Refresh. */
    fun refreshExplore(force: Boolean = true) {
        val s = _state.value
        if (s.exploreLoading) return
        if (!force && System.currentTimeMillis() - s.exploreRefreshMillis < 3 * 3600_000L) return
        _state.update { it.copy(exploreLoading = true) }
        viewModelScope.launch {
            try {
                val items = repo.refreshExplore()
                _state.update {
                    it.copy(explore = items, exploreRefreshMillis = store.exploreRefreshMillis, predictions = store.predictions)
                }
            } catch (e: Exception) {
                _state.update { it.copy(message = "Explore failed: ${e.message}") }
            } finally {
                _state.update { it.copy(exploreLoading = false) }
            }
        }
    }

    fun addSymbol(raw: String) {
        val symbol = raw.trim().uppercase()
        if (symbol.isEmpty() || !symbol.matches(Regex("[A-Z0-9.\\-]{1,10}"))) {
            _state.update { it.copy(message = "Enter a US ticker like AAPL or GOOGL") }
            return
        }
        store.watchlist = store.watchlist + symbol
        _state.update { it.copy(watchlist = store.watchlist, message = "$symbol added. Tap refresh to update.") }
    }

    fun removeSymbol(symbol: String) {
        store.watchlist = store.watchlist - symbol
        _state.update { it.copy(watchlist = store.watchlist) }
    }

    fun saveT212(settings: T212Settings) {
        store.t212 = settings
        _state.update { it.copy(t212 = store.t212, message = "Saved") }
    }

    fun testT212() {
        _state.update { it.copy(loading = true, message = null) }
        viewModelScope.launch {
            val msg = try {
                val holdings = repo.syncPortfolio()
                val tracked = holdings.count { it.symbol != null }
                val funds = holdings.count { it.isFund }
                "Connected: ${holdings.size} positions ($tracked tracked, $funds funds)"
            } catch (e: Exception) {
                "Connection failed: ${e.message}. Check the key, secret and Practice switch."
            }
            _state.update { it.copy(loading = false, message = msg, holdings = store.portfolioHoldings) }
        }
    }

    fun clearT212() {
        store.t212 = T212Settings("", "", false)
        store.portfolioHoldings = emptyList()
        _state.update { it.copy(t212 = store.t212, holdings = emptyList(), message = "Trading 212 disconnected") }
    }

    fun setBackgroundGuesses(on: Boolean) {
        store.backgroundGuesses = on
        _state.update { it.copy(backgroundGuesses = on) }
    }

    fun saveClaudeKey(key: String) {
        store.claudeKey = key.trim()
        _state.update {
            it.copy(
                claudeConfigured = store.claudeKey.isNotBlank(),
                claudeKeyHint = store.claudeKey.takeLast(4),
                message = if (key.isBlank()) "AI predictions off" else "Saved. Guesses start about a week before each report.",
            )
        }
        if (key.isNotBlank()) refresh()
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    /** Loads the prices for a chart once per app session (a few KB each). */
    fun loadChart(symbol: String) {
        if (symbol in _state.value.charts) return
        viewModelScope.launch {
            try {
                val closes = repo.chartPrices(symbol)
                _state.update { it.copy(charts = it.charts + (symbol to closes)) }
            } catch (e: Exception) {
                _state.update { it.copy(message = "Prices for $symbol failed: ${e.message}") }
            }
        }
    }
}
