package dev.opensms.app.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opensms.core.model.SearchFilter
import dev.opensms.core.model.SearchResponse
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SearchScreen(
    onAsk: suspend (String, SearchFilter) -> SearchResponse,
    onSelectMessage: (SmsMessage) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<SmsCategory?>(null) }
    var otpOnly by remember { mutableStateOf(false) }
    var unreadOnly by remember { mutableStateOf(false) }
    var starredOnly by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var response by remember { mutableStateOf(SearchResponse()) }

    val activeFilter = remember(selectedCategory, otpOnly, unreadOnly, starredOnly) {
        SearchFilter(
            categories = selectedCategory?.let { setOf(it) } ?: emptySet(),
            hasOtpOnly = otpOnly,
            unreadOnly = unreadOnly,
            starredOnly = starredOnly,
            limit = 100,
        )
    }
    val hasActiveCriteria = query.isNotBlank() ||
        selectedCategory != null ||
        otpOnly ||
        unreadOnly ||
        starredOnly

    LaunchedEffect(query, activeFilter) {
        if (!hasActiveCriteria) {
            response = SearchResponse()
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        if (query.isNotBlank()) delay(180)
        response = runCatching { onAsk(query, activeFilter) }.getOrDefault(SearchResponse())
        isSearching = false
    }

    val dateFormatter = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search SMS or ask (e.g. HDFC spend last month)") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        // Faceted filters (combinable with any text or NL query)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedCategory == SmsCategory.TRANSACTION,
                onClick = {
                    selectedCategory = if (selectedCategory == SmsCategory.TRANSACTION) null else SmsCategory.TRANSACTION
                },
                label = { Text("Transactions") },
            )
            FilterChip(
                selected = otpOnly,
                onClick = { otpOnly = !otpOnly },
                label = { Text("OTPs") },
            )
            FilterChip(
                selected = selectedCategory == SmsCategory.PERSONAL,
                onClick = {
                    selectedCategory = if (selectedCategory == SmsCategory.PERSONAL) null else SmsCategory.PERSONAL
                },
                label = { Text("Personal") },
            )
            FilterChip(
                selected = unreadOnly,
                onClick = { unreadOnly = !unreadOnly },
                label = { Text("Unread") },
            )
            FilterChip(
                selected = starredOnly,
                onClick = { starredOnly = !starredOnly },
                label = { Text("Starred") },
            )
            FilterChip(
                selected = selectedCategory == SmsCategory.PROMOTION,
                onClick = {
                    selectedCategory = if (selectedCategory == SmsCategory.PROMOTION) null else SmsCategory.PROMOTION
                },
                label = { Text("Promotions") },
            )
        }

        // Quick NL query suggestions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "Bank balances",
                "Top merchants",
                "My subscriptions",
                "Biggest expense",
                "Refunds & credits",
                "Spent this month",
                "Upcoming bills",
                "OTPs from today",
            ).forEach { suggestion ->
                SuggestionChip(
                    onClick = { query = suggestion },
                    label = { Text(suggestion) },
                )
            }
        }

        if (isSearching) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Spacer(Modifier.height(8.dp))

        response.answerCard?.let { card ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(card.title, style = MaterialTheme.typography.labelLarge)
                    Text(card.primaryValue, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(card.subtitle, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (hasActiveCriteria && !isSearching) {
            Text(
                text = if (response.messages.isEmpty()) {
                    "No matching SMS found"
                } else {
                    "${response.messages.size} result(s)"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(response.messages, key = { it.id }) { msg ->
                Card(
                    onClick = { onSelectMessage(msg) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = msg.contactName ?: msg.normalizedEntity,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = dateFormatter.format(Date(msg.timestampMillis)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = msg.body,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = msg.category.name.lowercase().replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            msg.otp?.let { otp ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = "OTP ${otp.code}",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
