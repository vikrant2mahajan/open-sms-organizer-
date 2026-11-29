package dev.opensms.core.classifier

import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage

/**
 * 100% on-device, zero-latency contextual Smart Reply generator for Personal SMS.
 * Never suggests replies for automated senders (OTPs, banks, promos, spam).
 */
object SmartReplyEngine {
    private val thanksRegex = Regex("""\b(thanks|thank\s+you|thx|ty|appreciate\s+it)\b""", RegexOption.IGNORE_CASE)
    private val locationRegex = Regex("""\b(where\s+are\s+you|where\s+r\s+u|reached|eta|how\s+far|on\s+your\s+way|coming\??)\b""", RegexOption.IGNORE_CASE)
    private val meetingRegex = Regex("""\b(coffee|lunch|dinner|meet|meeting|plan|still\s+on|free\s+at|tonight|tomorrow|catch\s+up)\b""", RegexOption.IGNORE_CASE)
    private val callRegex = Regex("""\b(call\s+me|free\s+to\s+talk|can\s+i\s+call|give\s+me\s+a\s+call|ring\s+me)\b""", RegexOption.IGNORE_CASE)
    private val greetingRegex = Regex("""^\s*(hi+|hey+|hello+|good\s+(morning|afternoon|evening)|gm|gn|good\s+night)\b""", RegexOption.IGNORE_CASE)
    private val confirmRegex = Regex("""\b(ok\??|okay\??|sounds\s+good|works\s+for\s+you|confirm|got\s+it|done\??)\b""", RegexOption.IGNORE_CASE)
    private val sorryRegex = Regex("""\b(sorry|apologies|my\s+bad|late)\b""", RegexOption.IGNORE_CASE)
    private val congratsRegex = Regex("""\b(happy\s+birthday|congrats|congratulations|happy\s+new\s+year|happy\s+diwali)\b""", RegexOption.IGNORE_CASE)

    fun suggestReplies(latestMessage: SmsMessage?): List<String> {
        if (latestMessage == null) return emptyList()
        if (!latestMessage.isIncoming) return emptyList()
        if (latestMessage.category != SmsCategory.PERSONAL) return emptyList()
        if (latestMessage.otp != null || latestMessage.transaction != null) return emptyList()

        val text = latestMessage.body.trim()
        if (text.isEmpty()) return emptyList()

        return when {
            congratsRegex.containsMatchIn(text) -> listOf("Thank you so much!", "Thanks a lot!", "Same to you!")
            thanksRegex.containsMatchIn(text) -> listOf("You're welcome!", "Anytime!", "No problem")
            locationRegex.containsMatchIn(text) -> listOf("On my way!", "5 mins away", "Just reached")
            callRegex.containsMatchIn(text) -> listOf("Calling you now", "Give me 5 mins", "Can't talk right now, text?")
            meetingRegex.containsMatchIn(text) -> listOf("Yes, see you then!", "On my way", "Can we reschedule?")
            sorryRegex.containsMatchIn(text) -> listOf("No worries!", "All good", "Take your time")
            confirmRegex.containsMatchIn(text) -> listOf("Sounds good!", "Yes, confirmed", "Got it, thanks")
            greetingRegex.containsMatchIn(text) -> listOf("Hey! How's it going?", "Hi! What's up?", "Good morning!")
            text.endsWith("?") -> listOf("Yes!", "Not right now", "Let me check & get back")
            else -> listOf("Got it, thanks!", "Sounds good", "Will get back to you")
        }
    }
}
