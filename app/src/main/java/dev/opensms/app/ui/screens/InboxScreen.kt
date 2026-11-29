package dev.opensms.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opensms.core.model.PhishingRiskLevel
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage

@Composable
fun InboxScreen(
    messages: List<SmsMessage>,
    hasReadSms: Boolean = true,
    isDefaultSmsApp: Boolean = true,
    syncProgress: Pair<Int, Int>? = null,
    onRequestSmsPermissions: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onRequestDefaultSms: () -> Unit = {},
    onCopyOtp: (String) -> Unit,
    onSelectMessage: (SmsMessage) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedCategory by remember { mutableStateOf<SmsCategory?>(null) }
    val filtered = remember(messages, selectedCategory) {
        if (selectedCategory == null) {
            messages.filter { it.category != SmsCategory.SPAM }
        } else {
            messages.filter { it.category == selectedCategory }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (!hasReadSms) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Preview Mode (7 sample SMS)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Grant SMS permission or set Open SMS as default to import & index all your real SMS locally.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRequestSmsPermissions) {
                            Text("Grant SMS")
                        }
                        TextButton(onClick = onRequestDefaultSms) {
                            Text("Set Default")
                        }
                        TextButton(onClick = onOpenAppSettings) {
                            Text("App Settings")
                        }
                    }
                }
            }
        } else if (!isDefaultSmsApp) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Read-Only Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Set Open SMS as default to send, receive & auto-clean SMS.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(onClick = onRequestDefaultSms) {
                        Text("Set Default")
                    }
                }
            }
        }

        if (syncProgress != null && syncProgress.second > 0 && syncProgress.first < syncProgress.second) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(
                    text = "Indexing SMS locally (${syncProgress.first} / ${syncProgress.second})…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (syncProgress.first.toFloat() / syncProgress.second.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("All") },
            )
            listOf(
                SmsCategory.PERSONAL to "Personal",
                SmsCategory.TRANSACTION to "Transactions",
                SmsCategory.PROMOTION to "Promotions",
                SmsCategory.SPAM to "Spam",
            ).forEach { (cat, label) ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(label) },
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(filtered, key = { it.id }) { msg ->
                SmsRowCard(
                    message = msg,
                    onCopyOtp = onCopyOtp,
                    onClick = { onSelectMessage(msg) },
                )
            }
        }
    }
}

@Composable
private fun SmsRowCard(
    message: SmsMessage,
    onCopyOtp: (String) -> Unit,
    onClick: () -> Unit,
) {
    val sender = message.contactName ?: message.normalizedEntity
    val initials = sender.take(2).uppercase()
    val hasPhishing = (message.phishing?.riskLevel ?: PhishingRiskLevel.NONE) != PhishingRiskLevel.NONE

    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = if (!message.isRead) 2.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = sender,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (!message.isRead) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!message.isRead) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = message.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (message.otp != null || hasPhishing) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        message.otp?.let { otp ->
                            AssistChip(
                                onClick = { onCopyOtp(otp.code) },
                                label = { Text("Copy ${otp.code}") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                            )
                        }
                        if (hasPhishing) {
                            AssistChip(
                                onClick = onClick,
                                label = { Text("Suspicious link") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
