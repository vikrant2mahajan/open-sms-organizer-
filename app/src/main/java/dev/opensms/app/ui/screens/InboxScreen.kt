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
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import dev.opensms.app.ui.TimeFormatters
import dev.opensms.core.model.PhishingRiskLevel
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage

private enum class InboxFilter(val label: String) {
    ALL("All"),
    PERSONAL("Personal"),
    TRANSACTION("Transactions"),
    PROMOTION("Promotions"),
    STARRED("Starred"),
    ARCHIVED("Archived"),
    SPAM("Spam"),
}

private data class ThreadSummary(
    val latest: SmsMessage,
    val unreadCount: Int,
    val hasStarred: Boolean,
    val isPinned: Boolean,
)

@Composable
fun InboxScreen(
    messages: List<SmsMessage>,
    pinnedThreadIds: Set<Long> = emptySet(),
    hasReadSms: Boolean = true,
    isDefaultSmsApp: Boolean = true,
    syncProgress: Pair<Int, Int>? = null,
    onRequestSmsPermissions: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onRequestDefaultSms: () -> Unit = {},
    onCopyOtp: (String) -> Unit,
    onSelectMessage: (SmsMessage) -> Unit,
    onTogglePinThread: (Long) -> Unit = {},
    onToggleStarMessage: (Long) -> Unit = {},
    onToggleArchiveThread: (Long) -> Unit = {},
    onMarkThreadRead: (Long, Boolean) -> Unit = { _, _ -> },
    onMoveSenderCategory: (SmsMessage, SmsCategory) -> Unit = { _, _ -> },
    onDeleteThread: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedFilter by remember { mutableStateOf(InboxFilter.ALL) }

    val threads = remember(messages, selectedFilter, pinnedThreadIds) {
        val grouped = messages.groupBy { if (it.threadId != 0L) it.threadId else it.id }
        grouped.values.mapNotNull { group ->
            val sorted = group.sortedByDescending { it.timestampMillis }
            val latest = sorted.first()
            val unreadCount = sorted.count { !it.isRead }
            val hasStarred = sorted.any { it.isStarred }
            val isArchived = latest.isArchived
            val isPinned = latest.threadId in pinnedThreadIds

            val matches = when (selectedFilter) {
                InboxFilter.ALL -> !isArchived && latest.category != SmsCategory.SPAM
                InboxFilter.PERSONAL -> !isArchived && latest.category == SmsCategory.PERSONAL
                InboxFilter.TRANSACTION -> !isArchived && latest.category == SmsCategory.TRANSACTION
                InboxFilter.PROMOTION -> !isArchived && latest.category == SmsCategory.PROMOTION
                InboxFilter.STARRED -> hasStarred
                InboxFilter.ARCHIVED -> isArchived
                InboxFilter.SPAM -> latest.category == SmsCategory.SPAM
            }
            if (!matches) {
                null
            } else {
                ThreadSummary(
                    latest = latest,
                    unreadCount = unreadCount,
                    hasStarred = hasStarred,
                    isPinned = isPinned,
                )
            }
        }.sortedWith(
            compareByDescending<ThreadSummary> { it.isPinned }
                .thenByDescending { it.latest.timestampMillis },
        )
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
            InboxFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter.label) },
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(threads, key = { it.latest.threadId.takeIf { id -> id != 0L } ?: it.latest.id }) { summary ->
                SmsRowCard(
                    summary = summary,
                    onCopyOtp = onCopyOtp,
                    onClick = { onSelectMessage(summary.latest) },
                    onTogglePin = { onTogglePinThread(summary.latest.threadId) },
                    onToggleStar = { onToggleStarMessage(summary.latest.id) },
                    onToggleArchive = { onToggleArchiveThread(summary.latest.threadId) },
                    onMarkReadToggle = { onMarkThreadRead(summary.latest.threadId, summary.unreadCount > 0) },
                    onMoveCategory = { cat -> onMoveSenderCategory(summary.latest, cat) },
                    onDelete = { onDeleteThread(summary.latest.threadId) },
                )
            }
        }
    }
}

@Composable
private fun SmsRowCard(
    summary: ThreadSummary,
    onCopyOtp: (String) -> Unit,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleStar: () -> Unit,
    onToggleArchive: () -> Unit,
    onMarkReadToggle: () -> Unit,
    onMoveCategory: (SmsCategory) -> Unit,
    onDelete: () -> Unit,
) {
    val message = summary.latest
    val sender = message.contactName ?: message.normalizedEntity
    val initials = sender.take(2).uppercase()
    val hasPhishing = (message.phishing?.riskLevel ?: PhishingRiskLevel.NONE) != PhishingRiskLevel.NONE
    val timeLabel = remember(message.timestampMillis) {
        TimeFormatters.formatInboxTimestamp(message.timestampMillis)
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = if (summary.unreadCount > 0) 2.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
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
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (summary.isPinned) {
                            Icon(
                                Icons.Filled.PushPin,
                                contentDescription = "Pinned",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (summary.hasStarred) {
                            Icon(
                                Icons.Filled.Star,
                                contentDescription = "Starred",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                        Text(
                            text = sender,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (summary.unreadCount > 0) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (timeLabel.isNotEmpty()) {
                            Text(
                                text = timeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (summary.unreadCount > 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = if (summary.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                        if (summary.unreadCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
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
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = "Thread actions",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(if (summary.isPinned) "Unpin thread" else "Pin thread") },
                        onClick = {
                            menuExpanded = false
                            onTogglePin()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (message.isStarred) "Unstar" else "Star") },
                        onClick = {
                            menuExpanded = false
                            onToggleStar()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (summary.unreadCount > 0) "Mark as read" else "Mark as unread") },
                        onClick = {
                            menuExpanded = false
                            onMarkReadToggle()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (message.isArchived) "Unarchive" else "Archive") },
                        onClick = {
                            menuExpanded = false
                            onToggleArchive()
                        },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Move sender → Personal") },
                        onClick = {
                            menuExpanded = false
                            onMoveCategory(SmsCategory.PERSONAL)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Move sender → Transactions") },
                        onClick = {
                            menuExpanded = false
                            onMoveCategory(SmsCategory.TRANSACTION)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Move sender → Promotions") },
                        onClick = {
                            menuExpanded = false
                            onMoveCategory(SmsCategory.PROMOTION)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Block sender (Spam)") },
                        onClick = {
                            menuExpanded = false
                            onMoveCategory(SmsCategory.SPAM)
                        },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Delete thread", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}
