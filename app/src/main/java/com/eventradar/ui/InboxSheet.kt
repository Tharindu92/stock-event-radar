package com.eventradar.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eventradar.data.InboxEntry

// The notification inbox: everything the app has notified you about, newest first.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxSheet(inbox: List<InboxEntry>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Notifications",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (inbox.isEmpty()) {
            Text(
                "Nothing yet. AI guesses, results, rallies before a report and after-hours moves show up here.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(20.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            items(inbox, key = { it.key }) { e ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(
                        (if (e.read) "" else "● ") + e.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (e.read) FontWeight.Normal else FontWeight.Bold,
                    )
                    Text(e.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
                    Text(
                        DateUtils.getRelativeTimeSpanString(e.timeMillis).toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                HorizontalDivider()
            }
        }
    }
}
