package dev.opensms.app.telephony

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.core.app.NotificationCompat
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage

object OtpNotificationManager {
    const val CHANNEL_PERSONAL = "opensms_personal"
    const val CHANNEL_OTP = "opensms_otp"
    const val CHANNEL_TRANSACTIONS = "opensms_transactions"

    const val ACTION_COPY_OTP = "dev.opensms.app.ACTION_COPY_OTP"
    const val EXTRA_OTP_CODE = "otp_code"
    const val EXTRA_MESSAGE_ID = "message_id"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channels = listOf(
            NotificationChannel(CHANNEL_PERSONAL, "Personal Messages", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_OTP, "Verification Codes (OTP)", NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
            NotificationChannel(CHANNEL_TRANSACTIONS, "Transactions & Bills", NotificationManager.IMPORTANCE_DEFAULT),
        )
        channels.forEach { nm.createNotificationChannel(it) }
    }

    fun notifyIncoming(context: Context, message: SmsMessage) {
        if (message.category == SmsCategory.PROMOTION || message.category == SmsCategory.SPAM) return
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val isOtp = message.otp != null
        val channelId = when {
            isOtp -> CHANNEL_OTP
            message.category == SmsCategory.PERSONAL -> CHANNEL_PERSONAL
            else -> CHANNEL_TRANSACTIONS
        }

        val sender = message.contactName ?: message.normalizedEntity
        val publicVersion = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(if (isOtp) "Verification code received" else "New message")
            .setContentText("Unlock to view")
            .build()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(sender)
            .setContentText(
                if (isOtp) "${message.otp!!.contextLabel} OTP: ${message.otp!!.code}" else message.body,
            )
            .setAutoCancel(true)
            .setVisibility(if (isOtp) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setPublicVersion(publicVersion)

        message.otp?.let { otp ->
            val copyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_COPY_OTP
                putExtra(EXTRA_OTP_CODE, otp.code)
                putExtra(EXTRA_MESSAGE_ID, message.id)
            }
            val copyPending = PendingIntent.getBroadcast(
                context,
                message.id.toInt(),
                copyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Copy ${otp.code}", copyPending)
        }

        nm.notify(message.id.toInt(), builder.build())
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == OtpNotificationManager.ACTION_COPY_OTP) {
            val code = intent.getStringExtra(OtpNotificationManager.EXTRA_OTP_CODE) ?: return
            val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
            val clip = ClipData.newPlainText("OTP", code).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
            }
            clipboard.setPrimaryClip(clip)
            val msgId = intent.getLongExtra(OtpNotificationManager.EXTRA_MESSAGE_ID, -1L)
            if (msgId != -1L) {
                context.getSystemService(NotificationManager::class.java)?.cancel(msgId.toInt())
            }
        }
    }
}
