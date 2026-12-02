package com.eventradar.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

// The Watchlist tab: tickers you follow and your Trading 212 holdings.

@Composable
fun WatchlistScreen(
    state: UiState,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var input by remember { mutableStateOf("") }
    LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("US ticker, e.g. NVDA") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onAdd(input); input = "" }) { Text("Add") }
            }
            SectionTitle("My watchlist")
            if (state.watchlist.isEmpty()) Text("Empty", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.watchlist.toList(), key = { "w_$it" }) { symbol ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(symbol, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { onRemove(symbol) }) { Icon(Icons.Default.Delete, "Remove $symbol") }
            }
            HorizontalDivider()
        }
        item {
            SectionTitle("From Trading 212")
            if (!state.t212.configured) {
                Text("Not connected. Add a read-only API key in Settings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (state.holdings.isEmpty()) {
                Text("No positions loaded yet. Tap refresh.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(state.holdings, key = { "h_${it.t212Ticker}" }) { h ->
            Row(Modifier.padding(vertical = 8.dp)) {
                Text(h.symbol ?: h.t212Ticker, Modifier.width(90.dp), fontWeight = FontWeight.SemiBold)
                val note = when {
                    h.isFund -> " (fund, no earnings)"
                    h.symbol == null -> " (non-US, not tracked yet)"
                    !h.t212Ticker.endsWith("_US_EQ") -> " (via ${h.t212Ticker})"
                    else -> ""
                }
                Text(
                    h.name + note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (h.symbol == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
    )
}

// ---------------------------------------------------------------- Settings
