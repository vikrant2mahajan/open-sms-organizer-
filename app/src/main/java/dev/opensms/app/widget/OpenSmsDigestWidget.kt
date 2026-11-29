package dev.opensms.app.widget

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import dev.opensms.app.MainActivity
import dev.opensms.app.data.OpenSmsRepository
import dev.opensms.core.model.DigestCard

/**
 * Jetpack Glance Prioritized SMS Digest Widget (FR-11).
 * Supports carousel Prev/Next stepping, 1-tap Copy OTP, safe Dismiss (widget-only),
 * and guarded 2-step Permanent Delete ("Delete" -> "Confirm Del").
 */
class OpenSmsDigestWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = OpenSmsRepository(context)
        repo.syncFromTelephony()
        val cards = repo.prioritizedDigest(maskFinance = true)

        provideContent {
            val prefs = currentState<Preferences>()
            val index = (prefs[KEY_CARD_INDEX] ?: 0).coerceIn(0, (cards.size - 1).coerceAtLeast(0))
            val pendingDeleteId = prefs[KEY_PENDING_DELETE_ID] ?: -1L
            DigestWidgetContent(
                cards = cards,
                activeIndex = index,
                pendingDeleteId = pendingDeleteId,
            )
        }
    }

    companion object {
        val KEY_CARD_INDEX = intPreferencesKey("card_index")
        val KEY_PENDING_DELETE_ID = longPreferencesKey("pending_delete_id")
        val PARAM_DELTA = ActionParameters.Key<Int>("delta")
        val PARAM_MESSAGE_ID = ActionParameters.Key<Long>("message_id")
        val PARAM_OTP = ActionParameters.Key<String>("otp")
    }
}

@Composable
private fun DigestWidgetContent(
    cards: List<DigestCard>,
    activeIndex: Int,
    pendingDeleteId: Long,
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .padding(12.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            Text(
                text = "Open SMS · Digest (${if (cards.isEmpty()) 0 else activeIndex + 1}/${cards.size})",
                style = TextStyle(fontWeight = FontWeight.Bold),
            )
        }
        Spacer(modifier = GlanceModifier.height(8.dp))

        if (cards.isEmpty()) {
            Text(text = "All caught up — no priority messages.")
        } else {
            val card = cards[activeIndex]
            Text(
                text = card.senderTitle,
                style = TextStyle(fontWeight = FontWeight.Medium),
            )
            Text(text = card.summary)
            Spacer(modifier = GlanceModifier.height(8.dp))

            Row(modifier = GlanceModifier.fillMaxWidth()) {
                if (card.otpCode != null) {
                    Button(
                        text = "Copy ${card.otpCode}",
                        onClick = actionRunCallback<CopyOtpAction>(
                            actionParametersOf(OpenSmsDigestWidget.PARAM_OTP to card.otpCode!!),
                        ),
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                }
                Button(
                    text = "Dismiss",
                    onClick = actionRunCallback<DismissCardAction>(
                        actionParametersOf(OpenSmsDigestWidget.PARAM_MESSAGE_ID to card.messageId),
                    ),
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                Button(
                    text = if (pendingDeleteId == card.messageId) "Confirm Del" else "Delete",
                    onClick = actionRunCallback<GuardedDeleteAction>(
                        actionParametersOf(OpenSmsDigestWidget.PARAM_MESSAGE_ID to card.messageId),
                    ),
                )
            }

            if (cards.size > 1) {
                Spacer(modifier = GlanceModifier.height(6.dp))
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    Button(
                        text = "Prev",
                        onClick = actionRunCallback<StepCarouselAction>(
                            actionParametersOf(OpenSmsDigestWidget.PARAM_DELTA to -1),
                        ),
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Button(
                        text = "Next",
                        onClick = actionRunCallback<StepCarouselAction>(
                            actionParametersOf(OpenSmsDigestWidget.PARAM_DELTA to 1),
                        ),
                    )
                }
            }
        }
    }
}

class StepCarouselAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val delta = parameters[OpenSmsDigestWidget.PARAM_DELTA] ?: 1
        val count = OpenSmsRepository(context).prioritizedDigest().size.coerceAtLeast(1)
        updateAppWidgetState(context, glanceId) { prefs ->
            val current = prefs[OpenSmsDigestWidget.KEY_CARD_INDEX] ?: 0
            prefs[OpenSmsDigestWidget.KEY_CARD_INDEX] = (current + delta + count) % count
            prefs[OpenSmsDigestWidget.KEY_PENDING_DELETE_ID] = -1L
        }
        OpenSmsDigestWidget().update(context, glanceId)
    }
}

class DismissCardAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val messageId = parameters[OpenSmsDigestWidget.PARAM_MESSAGE_ID] ?: return
        OpenSmsRepository(context).dismissFromDigest(messageId)
        updateAppWidgetState(context, glanceId) { prefs ->
            prefs[OpenSmsDigestWidget.KEY_PENDING_DELETE_ID] = -1L
        }
        OpenSmsDigestWidget().update(context, glanceId)
    }
}

class GuardedDeleteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val messageId = parameters[OpenSmsDigestWidget.PARAM_MESSAGE_ID] ?: return
        var shouldDelete = false
        updateAppWidgetState(context, glanceId) { prefs ->
            if (prefs[OpenSmsDigestWidget.KEY_PENDING_DELETE_ID] == messageId) {
                shouldDelete = true
                prefs[OpenSmsDigestWidget.KEY_PENDING_DELETE_ID] = -1L
            } else {
                prefs[OpenSmsDigestWidget.KEY_PENDING_DELETE_ID] = messageId
            }
        }
        if (shouldDelete) {
            OpenSmsRepository(context).deleteMessagePermanently(messageId)
        }
        OpenSmsDigestWidget().update(context, glanceId)
    }
}

class CopyOtpAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val code = parameters[OpenSmsDigestWidget.PARAM_OTP] ?: return
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("OTP", code).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
        }
        clipboard.setPrimaryClip(clip)
    }
}

class OpenSmsDigestWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = OpenSmsDigestWidget()
}
