package dev.opensms.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import dev.opensms.app.data.SwipeAction
import dev.opensms.app.ui.TimeFormatters
import dev.opensms.core.model.DigestCard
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    messages: List<SmsMessage>,
    pinnedThreadIds: Set<Long> = emptySet(),
    digestCards: List<DigestCard> = emptyList(),
    hasReadSms: Boolean = true,
    isDefaultSmsApp: Boolean = true,
    syncProgress: Pair<Int, Int>? = null,
    swipeRightAction: SwipeAction = SwipeAction.ARCHIVE,
    swipeLeftAction: SwipeAction = SwipeAction.DELETE,
    onRequestSmsPermissions: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onRequestDefaultSms: () -> Unit = {},
    onCopyOtp: (String) -> Unit,
    onSelectMessage: (SmsMessage) -> Unit,
    onOpenDigestCard: (DigestCard) -> Unit = {},
    onDismissDigestCard: (Long) -> Unit = {},
    onDisableDigest: () -> Unit = {},
    onTogglePinThread: (Long) -> Unit = {},
    onToggleStarMessage: (Long) -> Unit = {},
    onToggleArchiveThread: (Long) -> Unit = {},
    onMarkThreadRead: (Long, Boolean) -> Unit = { _, _ -> },
    onMoveSenderCategory: (SmsMessage, SmsCategory) -> Unit = { _, _ -> },
    onDeleteThreads: (Set<Long>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedFilter by remember { mutableStateOf(InboxFilter.ALL) }
    var selectedThreadIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingDeleteThreadIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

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
        if (selectedThreadIds.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedThreadIds = emptySet() }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear selection")
                        }
                        Text(
                            text = "${selectedThreadIds.size} selected",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row {
                        IconButton(
                            onClick = {
                                selectedThreadIds.forEach { onMarkThreadRead(it, true) }
                                selectedThreadIds = emptySet()
                            },
                        ) {
                            Icon(Icons.Outlined.MarkEmailRead, contentDescription = "Mark selected read")
                        }
                        IconButton(
                            onClick = {
                                selectedThreadIds.forEach { onToggleArchiveThread(it) }
                                selectedThreadIds = emptySet()
                            },
                        ) {
                            Icon(Icons.Outlined.Archive, contentDescription = "Archive selected")
                        }
                        IconButton(
                            onClick = { pendingDeleteThreadIds = selectedThreadIds },
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = "Delete selected",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }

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

        if (selectedFilter == InboxFilter.ALL && selectedThreadIds.isEmpty() && digestCards.isNotEmpty()) {
            val topDigest = digestCards.take(3)
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Smart Digest (${topDigest.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    TextButton(
                        onClick = onDisableDigest,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("Hide", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    topDigest.forEach { card ->
                        Card(
                            onClick = {
                                if (card.otpCode != null) {
                                    onCopyOtp(card.otpCode!!)
                                } else {
                                    onOpenDigestCard(card)
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                            modifier = Modifier.width(230.dp),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = card.senderTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { onDismissDigestCard(card.messageId) },
                                        modifier = Modifier.size(20.dp),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "Dismiss",
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = card.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = card.actionLabel ?: "Open",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(threads, key = { it.latest.threadId.takeIf { id -> id != 0L } ?: it.latest.id }) { summary ->
                val threadId = summary.latest.threadId
                val isSelected = threadId in selectedThreadIds
                val dismissState = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        val action = when (value) {
                            SwipeToDismissBoxValue.StartToEnd -> swipeRightAction
                            SwipeToDismissBoxValue.EndToStart -> swipeLeftAction
                            SwipeToDismissBoxValue.Settled -> SwipeAction.NONE
                        }
                        when (action) {
                            SwipeAction.ARCHIVE -> onToggleArchiveThread(threadId)
                            SwipeAction.DELETE -> pendingDeleteThreadIds = setOf(threadId)
                            SwipeAction.MARK_READ -> onMarkThreadRead(threadId, summary.unreadCount > 0)
                            SwipeAction.PIN -> onTogglePinThread(threadId)
                            SwipeAction.NONE -> Unit
                        }
                        false
                    },
                )

                SwipeToDismissBox(
                    state = dismissState,
                    enableDismissFromStartToEnd = selectedThreadIds.isEmpty() && swipeRightAction != SwipeAction.NONE,
                    enableDismissFromEndToStart = selectedThreadIds.isEmpty() && swipeLeftAction != SwipeAction.NONE,
                    backgroundContent = {
                        val isRightSwipe = dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                        val activeAction = if (isRightSwipe) swipeRightAction else swipeLeftAction
                        val bgColor = when (activeAction) {
                            SwipeAction.DELETE -> MaterialTheme.colorScheme.errorContainer
                            SwipeAction.PIN, SwipeAction.MARK_READ -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.primaryContainer
                        }
                        val iconTint = when (activeAction) {
                            SwipeAction.DELETE -> MaterialTheme.colorScheme.onErrorContainer
                            SwipeAction.PIN, SwipeAction.MARK_READ -> MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        val icon = when (activeAction) {
                            SwipeAction.DELETE -> Icons.Outlined.Delete
                            SwipeAction.MARK_READ -> Icons.Outlined.MarkEmailRead
                            SwipeAction.PIN -> Icons.Filled.PushPin
                            else -> Icons.Outlined.Archive
                        }
                        val label = when (activeAction) {
                            SwipeAction.ARCHIVE -> if (summary.latest.isArchived) "Unarchive" else "Archive"
                            SwipeAction.DELETE -> "Delete"
                            SwipeAction.MARK_READ -> if (summary.unreadCount > 0) "Mark Read" else "Mark Unread"
                            SwipeAction.PIN -> if (summary.isPinned) "Unpin" else "Pin"
                            SwipeAction.NONE -> ""
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                                .background(bgColor)
                                .padding(horizontal = 20.dp),
                            contentAlignment = if (isRightSwipe) Alignment.CenterStart else Alignment.CenterEnd,
                        ) {
                            if (activeAction != SwipeAction.NONE) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = iconTint,
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = iconTint,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    },
                ) {
                    SmsRowCard(
                        summary = summary,
                        isSelected = isSelected,
                        onCopyOtp = onCopyOtp,
                        onClick = {
                            if (selectedThreadIds.isNotEmpty()) {
                                selectedThreadIds = if (isSelected) {
                                    selectedThreadIds - threadId
                                } else {
                                    selectedThreadIds + threadId
                                }
                            } else {
                                onSelectMessage(summary.latest)
                            }
                        },
                        onLongClick = {
                            selectedThreadIds = if (isSelected) {
                                selectedThreadIds - threadId
                            } else {
                                selectedThreadIds + threadId
                            }
                        },
                        onTogglePin = { onTogglePinThread(threadId) },
                        onToggleStar = { onToggleStarMessage(summary.latest.id) },
                        onToggleArchive = { onToggleArchiveThread(threadId) },
                        onMarkReadToggle = { onMarkThreadRead(threadId, summary.unreadCount > 0) },
                        onMoveCategory = { cat -> onMoveSenderCategory(summary.latest, cat) },
                        onDelete = { pendingDeleteThreadIds = setOf(threadId) },
                    )
                }
            }
        }
    }

    if (pendingDeleteThreadIds.isNotEmpty()) {
        val count = pendingDeleteThreadIds.size
        AlertDialog(
            onDismissRequest = { pendingDeleteThreadIds = emptySet() },
            title = { Text(if (count == 1) "Delete thread?" else "Delete $count threads?") },
            text = {
                Text(
                    if (isDefaultSmsApp) {
                        "This permanently deletes the selected conversation(s) from your device."
                    } else {
                        "This removes the conversation(s) from Open SMS. Set Open SMS as default to also delete from system SMS."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = pendingDeleteThreadIds
                        pendingDeleteThreadIds = emptySet()
                        selectedThreadIds = selectedThreadIds - toDelete
                        onDeleteThreads(toDelete)
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteThreadIds = emptySet() }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmsRowCard(
    summary: ThreadSummary,
    isSelected: Boolean,
    onCopyOtp: (String) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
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
        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        tonalElevation = if (summary.unreadCount > 0 || isSelected) 2.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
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
