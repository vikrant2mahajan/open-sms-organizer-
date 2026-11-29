package dev.opensms.app.telephony

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import dev.opensms.app.data.OpenSmsRepository

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val isDefault = RoleSmsHelper.isDefaultSmsApp(context)

        // When default SMS app, handle SMS_DELIVER (insert + index + notify).
        // When not default SMS app, handle SMS_RECEIVED (index + notify only) to avoid duplicates.
        val shouldProcess = when (action) {
            Telephony.Sms.Intents.SMS_DELIVER_ACTION -> true
            Telephony.Sms.Intents.SMS_RECEIVED_ACTION -> !isDefault
            else -> false
        }
        if (!shouldProcess) return

        val pdus = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (pdus.isEmpty()) return

        val sender = pdus.first().displayOriginatingAddress.orEmpty()
        val body = pdus.joinToString(separator = "") { it.displayMessageBody.orEmpty() }
        val timestamp = pdus.first().timestampMillis
        val simSlot = intent.getIntExtra("slot", intent.getIntExtra("android.telephony.extra.SLOT_INDEX", 0))

        var id = timestamp
        var threadId = runCatching { Telephony.Threads.getOrCreateThreadId(context, sender) }
            .getOrElse { sender.hashCode().toLong() }

        if (action == Telephony.Sms.Intents.SMS_DELIVER_ACTION) {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, sender)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, timestamp)
                put(Telephony.Sms.READ, 0)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            }
            val insertedUri = runCatching {
                context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
            }.getOrNull()
            id = insertedUri?.lastPathSegment?.toLongOrNull() ?: timestamp
        }

        val repo = OpenSmsRepository(context.applicationContext)
        val enriched = repo.ingestIncomingSms(
            id = id,
            threadId = threadId,
            address = sender,
            body = body,
            timestampMillis = timestamp,
            simSlot = simSlot,
        )
        OtpNotificationManager.notifyIncoming(context, enriched)
    }
}

class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Required by Android Default SMS App (ROLE_SMS) contract.
    }
}

class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
