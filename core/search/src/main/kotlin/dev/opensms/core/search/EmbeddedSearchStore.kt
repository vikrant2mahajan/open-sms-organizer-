package dev.opensms.core.search

import dev.opensms.core.model.DigestCard
import dev.opensms.core.model.ExpenseDashboard
import dev.opensms.core.model.SearchFilter
import dev.opensms.core.model.SmsMessage

interface EmbeddedSearchStore {
    fun upsert(message: SmsMessage)
    fun upsertAll(messages: List<SmsMessage>)
    fun delete(messageId: Long)
    fun search(filter: SearchFilter): List<SmsMessage>
    fun sumDebits(filter: SearchFilter): Pair<Double, List<Long>>
    fun buildExpenseDashboard(currency: String = "INR", nowMillis: Long = System.currentTimeMillis()): ExpenseDashboard
    fun buildPrioritizedDigest(
        nowMillis: Long = System.currentTimeMillis(),
        maxItems: Int = 10,
        maskFinanceAmounts: Boolean = true,
    ): List<DigestCard>
}

/**
 * Plug-in interface for Phase 3 lightweight on-device SLM (llama.cpp GGUF / LiteRT-LM).
 * The LLM never accesses raw storage directly; it calls [EmbeddedSearchStore] tools and
 * synthesizes grounded answers with clickable source message citations.
 */
interface LocalLlmSynthesizer {
    suspend fun synthesizeAnswer(
        userQuestion: String,
        retrievedMessages: List<SmsMessage>,
        computedAggregate: String? = null,
    ): String?
}
