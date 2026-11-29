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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.opensms.app.data.SimOption
import dev.opensms.app.intelligence.OnDeviceEntityActionExtractor
import dev.opensms.app.intelligence.OnDeviceSmartReplyProvider
import dev.opensms.app.intelligence.SmartEntityAction
import dev.opensms.app.ui.TimeFormatters
import dev.opensms.core.model.PhishingRiskLevel
import dev.opensms.core.model.SmsMessage

@Composable
fun ConversationScreen(
    messages: List<SmsMessage>,
    activeSims: List<SimOption> = emptyList(),
    onCopyOtp: (String) -> Unit,
    onToggleStarMessage: (Long) -> Unit = {},
    onDeleteMessage: (Long) -> Unit = {},
    onSendReply: (body: String, subscriptionId: Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember { mutableStateOf("") }
    var selectedSubId by remember(activeSims) { mutableStateOf(activeSims.firstOrNull()?.subscriptionId) }
    var pendingDeleteMessage by remember { mutableStateOf<SmsMessage?>(null) }
    val newestFirst = remember(messages) { messages.sortedByDescending { it.timestampMillis } }
    val context = LocalContext.current
    var smartReplies by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(newestFirst.firstOrNull()?.id, newestFirst.size) {
        smartReplies = runCatching {
            OnDeviceSmartReplyProvider.suggestReplies(messages)
        }.getOrDefault(emptyList())
    }

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            reverseLayout = true,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(newestFirst, key = { it.id }) { msg ->
                val align = if (msg.isIncoming) Alignment.Start else Alignment.End
                val bg = if (msg.isIncoming) {
                    MaterialTheme.colorScheme.surfaceVariant
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }
                val hasPhishing = (msg.phishing?.riskLevel ?: PhishingRiskLevel.NONE) != PhishingRiskLevel.NONE
                val timestampText = remember(msg.timestampMillis) {
                    TimeFormatters.formatBubbleTimestamp(msg.timestampMillis)
                }
                var entityActions by remember(msg.id) { mutableStateOf<List<SmartEntityAction>>(emptyList()) }
                LaunchedEffect(msg.id) {
                    if (msg.isIncoming) {
                        entityActions = OnDeviceEntityActionExtractor.extractActions(context, msg)
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = align,
                ) {
                    Surface(
                        color = bg,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.widthIn(max = 310.dp),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(text = msg.body, style = MaterialTheme.typography.bodyMedium)
                            msg.otp?.let { otp ->
                                Spacer(Modifier.height(6.dp))
                                AssistChip(
                                    onClick = { onCopyOtp(otp.code) },
                                    label = { Text("Copy ${otp.code}") },
                                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                                )
                            }
                            if (entityActions.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    entityActions.forEach { action ->
                                        AssistChip(
                                            onClick = { runCatching { context.startActivity(action.intent) } },
                                            label = { Text(action.label) },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Outlined.Event,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            if (hasPhishing) {
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                    Text(
                                        text = "Suspicious link (${msg.phishing!!.riskLevel}): inspect before opening",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = timestampText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                IconButton(
                                    onClick = { onToggleStarMessage(msg.id) },
                                    modifier = Modifier.size(20.dp),
                                ) {
                                    Icon(
                                        imageVector = if (msg.isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                        contentDescription = if (msg.isStarred) "Unstar" else "Star",
                                        modifier = Modifier.size(14.dp),
                                        tint = if (msg.isStarred) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                                IconButton(
                                    onClick = { pendingDeleteMessage = msg },
                                    modifier = Modifier.size(20.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = "Delete message",
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (smartReplies.isNotEmpty() && draft.isBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = "Smart replies",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                smartReplies.forEach { suggestion ->
                    SuggestionChip(
                        onClick = { onSendReply(suggestion, selectedSubId) },
                        label = { Text(suggestion) },
                    )
                }
            }
        }

        if (activeSims.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                activeSims.forEach { sim ->
                    FilterChip(
                        selected = selectedSubId == sim.subscriptionId,
                        onClick = { selectedSubId = sim.subscriptionId },
                        label = { Text(sim.displayName) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Text message") },
                shape = RoundedCornerShape(24.dp),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            FilledIconButton(
                onClick = {
                    if (draft.isNotBlank()) {
                        onSendReply(draft, selectedSubId)
                        draft = ""
                    }
                },
                enabled = draft.isNotBlank(),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send SMS")
            }
        }
    }

    pendingDeleteMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { pendingDeleteMessage = null },
            title = { Text("Delete message?") },
            text = { Text("This will delete this SMS from the conversation.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteMessage = null
                        onDeleteMessage(msg.id)
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteMessage = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}
