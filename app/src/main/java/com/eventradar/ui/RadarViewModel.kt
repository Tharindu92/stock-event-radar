package com.eventradar.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eventradar.data.HistoryRow
import com.eventradar.data.Holding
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
    val history: List<HistoryRow> = emptyList(),
    val historyProgress: Pair<Int, Int>? = null, // (done, total) while loading
)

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
        )
    )
    val state: StateFlow<UiState> = _state

    init {
        // Refresh on open if the data is older than 6 hours.
        if (System.currentTimeMillis() - store.lastRefreshMillis > 6 * 3600_000L) refresh()
    }

    fun refresh(notify: Boolean = false) {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, message = null) }
        viewModelScope.launch {
            try {
                val result = repo.refresh()
                if (notify) Notifier.notifyUpcoming(getApplication(), store, result.items, force = true)
                _state.update {
                    it.copy(
                        items = result.items,
                        warnings = result.warnings,
                        lastRefreshMillis = store.lastRefreshMillis,
                        holdings = store.portfolioHoldings,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(warnings = listOf("Refresh failed: ${e.message}")) }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun loadHistory() {
        if (_state.value.historyProgress != null) return
        _state.update { it.copy(historyProgress = 0 to 0) }
        viewModelScope.launch {
            try {
                val rows = repo.historyTable { done, total ->
                    _state.update { it.copy(historyProgress = done to total) }
                }
                _state.update { it.copy(history = rows) }
            } catch (e: Exception) {
                _state.update { it.copy(message = "History failed: ${e.message}") }
            } finally {
                _state.update { it.copy(historyProgress = null) }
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

    fun consumeMessage() = _state.update { it.copy(message = null) }
}
