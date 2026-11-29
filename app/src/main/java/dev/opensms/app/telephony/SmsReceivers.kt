package dev.opensms.app.telephony

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import dev.opensms.core.classifier.SmsEnricher

class SmsReceiver : BroadcastReceiver() {
    private val enricher = SmsEnricher()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val pdus = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (pdus.isEmpty()) return

        val sender = pdus.first().displayOriginatingAddress.orEmpty()
        val body = pdus.joinToString(separator = "") { it.displayMessageBody.orEmpty() }
        val timestamp = pdus.first().timestampMillis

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
        val id = insertedUri?.lastPathSegment?.toLongOrNull() ?: timestamp

        val enriched = enricher.enrich(
            id = id,
            threadId = sender.hashCode().toLong(),
            rawAddress = sender,
            contactName = null,
            body = body,
            timestampMillis = timestamp,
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
