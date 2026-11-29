package dev.opensms.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opensms.core.model.ReminderItem

@Composable
fun RemindersScreen(
    reminders: List<ReminderItem>,
    modifier: Modifier = Modifier,
) {
    if (reminders.isEmpty()) {
        Column(modifier = modifier.fillMaxSize().padding(24.dp)) {
            Text("No upcoming reminders", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Bills, insurance renewals, flights, trains, and delivery alerts extracted from SMS appear here automatically.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(reminders, key = { it.id }) { rem ->
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(rem.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    val subtitle = listOfNotNull(
                        rem.referenceNumber?.let { "Ref: $it" },
                        rem.dueDateIso?.let { "Due: $it" },
                        rem.amount?.let { "${rem.currency} ${"%,.0f".format(it)}" },
                    ).joinToString(" · ")
                    if (subtitle.isNotEmpty()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    rem.actionLabel?.let { label ->
                        Spacer(Modifier.height(6.dp))
                        Row {
                            AssistChip(onClick = {}, label = { Text(label) })
                        }
                    }
                }
            }
        }
    }
}
