package dev.opensms.app.intelligence

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import android.view.textclassifier.TextLinks
import com.google.mlkit.nl.smartreply.SmartReply
import com.google.mlkit.nl.smartreply.SmartReplySuggestionResult
import com.google.mlkit.nl.smartreply.TextMessage
import dev.opensms.core.classifier.SmartReplyEngine
import dev.opensms.core.model.PhishingRiskLevel
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class SmartEntityAction(
    val id: String,
    val label: String,
    val entityType: String,
    val intent: Intent,
)

/**
 * 100% on-device neural Smart Reply powered by Google ML Kit Smart Reply (offline bundled model)
 * with deterministic fallback via [SmartReplyEngine].
 */
object OnDeviceSmartReplyProvider {
    suspend fun suggestReplies(messages: List<SmsMessage>): List<String> {
        val latest = messages.maxByOrNull { it.timestampMillis } ?: return emptyList()
        if (!latest.isIncoming) return emptyList()
        if (latest.category != SmsCategory.PERSONAL) return emptyList()
        if (latest.otp != null || latest.transaction != null) return emptyList()

        val recentHistory = messages
            .sortedBy { it.timestampMillis }
            .takeLast(8)
            .filter { it.body.isNotBlank() }
        if (recentHistory.isEmpty()) return emptyList()

        val mlReplies = withTimeoutOrNull(1500L) {
            runCatching { queryMlKitSmartReply(recentHistory) }.getOrDefault(emptyList())
        }.orEmpty()

        return if (mlReplies.isNotEmpty()) {
            mlReplies.distinct().take(3)
        } else {
            SmartReplyEngine.suggestReplies(latest)
        }
    }

    private suspend fun queryMlKitSmartReply(history: List<SmsMessage>): List<String> =
        suspendCancellableCoroutine { cont ->
            val conversation = history.map { msg ->
                if (msg.isIncoming) {
                    TextMessage.createForRemoteUser(
                        msg.body.take(400),
                        msg.timestampMillis,
                        msg.address.ifBlank { "remote" },
                    )
                } else {
                    TextMessage.createForLocalUser(
                        msg.body.take(400),
                        msg.timestampMillis,
                    )
                }
            }
            val client = SmartReply.getClient()
            client.suggestReplies(conversation)
                .addOnSuccessListener { result ->
                    if (!cont.isActive) return@addOnSuccessListener
                    if (result.status == SmartReplySuggestionResult.STATUS_SUCCESS) {
                        cont.resume(result.suggestions.map { it.text }.filter { it.isNotBlank() })
                    } else {
                        cont.resume(emptyList())
                    }
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }
}

/**
 * 100% on-device entity extraction using Android's native neural TextClassifier (API 28+).
 * Extracts safe actionable chips (Calendar event, Maps, Call, Email, Flight) from SMS text,
 * intentionally skipping URLs on messages with phishing risk.
 */
object OnDeviceEntityActionExtractor {
    suspend fun extractActions(
        context: Context,
        message: SmsMessage,
    ): List<SmartEntityAction> = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return@withContext emptyList()
        val body = message.body.trim()
        if (body.length < 4) return@withContext emptyList()
        val hasPhishing = (message.phishing?.riskLevel ?: PhishingRiskLevel.NONE) != PhishingRiskLevel.NONE

        runCatching {
            val tcm = context.getSystemService(TextClassificationManager::class.java) ?: return@runCatching emptyList()
            val classifier = tcm.textClassifier
            val request = TextLinks.Request.Builder(body).build()
            val links = classifier.generateLinks(request)
            val actions = mutableListOf<SmartEntityAction>()
            val seen = mutableSetOf<String>()

            for (link in links.links) {
                if (link.entityCount == 0) continue
                val entityType = link.getEntity(0)
                val snippet = body.substring(
                    link.start.coerceIn(0, body.length),
                    link.end.coerceIn(0, body.length),
                ).trim()
                if (snippet.isBlank()) continue

                val action = when (entityType) {
                    TextClassifier.TYPE_DATE, TextClassifier.TYPE_DATE_TIME -> {
                        val intent = Intent(Intent.ACTION_INSERT).apply {
                            data = CalendarContract.Events.CONTENT_URI
                            putExtra(CalendarContract.Events.TITLE, message.reminder?.title ?: (message.contactName ?: message.normalizedEntity))
                            putExtra(CalendarContract.Events.DESCRIPTION, body.take(300))
                        }
                        SmartEntityAction(
                            id = "cal-$snippet",
                            label = "Add to Calendar ($snippet)",
                            entityType = entityType,
                            intent = intent,
                        )
                    }
                    TextClassifier.TYPE_ADDRESS -> {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(snippet)}"))
                        SmartEntityAction(
                            id = "map-$snippet",
                            label = "Maps: ${snippet.take(22)}",
                            entityType = entityType,
                            intent = intent,
                        )
                    }
                    TextClassifier.TYPE_PHONE -> {
                        val digits = snippet.filter { it.isDigit() || it == '+' }
                        if (digits.length >= 6 && digits != message.address.filter { it.isDigit() || it == '+' }) {
                            SmartEntityAction(
                                id = "call-$digits",
                                label = "Call $snippet",
                                entityType = entityType,
                                intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")),
                            )
                        } else {
                            null
                        }
                    }
                    TextClassifier.TYPE_EMAIL -> {
                        SmartEntityAction(
                            id = "mail-$snippet",
                            label = "Email ${snippet.take(22)}",
                            entityType = entityType,
                            intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$snippet")),
                        )
                    }
                    TextClassifier.TYPE_FLIGHT_NUMBER -> {
                        val intent = Intent(Intent.ACTION_INSERT).apply {
                            data = CalendarContract.Events.CONTENT_URI
                            putExtra(CalendarContract.Events.TITLE, "Flight $snippet")
                            putExtra(CalendarContract.Events.DESCRIPTION, body.take(300))
                        }
                        SmartEntityAction(
                            id = "flight-$snippet",
                            label = "Flight $snippet",
                            entityType = entityType,
                            intent = intent,
                        )
                    }
                    TextClassifier.TYPE_URL -> {
                        // Never surface quick-open URL chips if phishing risk is present
                        if (hasPhishing) null else null
                    }
                    else -> null
                }

                if (action != null && seen.add(action.id)) {
                    actions += action
                    if (actions.size >= 2) break
                }
            }
            actions
        }.getOrDefault(emptyList())
    }
}
