package dev.opensms.core.search

import dev.opensms.core.classifier.SmsEnricher
import dev.opensms.core.model.DigestPriority
import dev.opensms.core.model.ExpenseCategory
import dev.opensms.core.model.SearchFilter
import dev.opensms.core.model.SmsCategory
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

class EmbeddedSearchStoreTest {
    private val enricher = SmsEnricher()

    private fun epoch(year: Int, month: Int, day: Int, hour: Int = 10, minute: Int = 0): Long =
        LocalDate.of(year, month, day).atTime(hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun `indexes SMS in SQLite FTS5, runs faceted search, NL queries, MoM dashboard, and Glance digest`() = runTest {
        SqliteEmbeddedSearchStore().use { store ->
            val now = epoch(2026, 11, 29, 12, 5)
            val messages = listOf(
                enricher.enrich(1, 1, "AD-HDFCBK-S", null, "Spent Rs.1000.00 On HDFC Bank Card XX1234 at Swiggy. Avbl bal Rs.50000", epoch(2026, 10, 15)),
                enricher.enrich(2, 1, "AD-HDFCBK-S", null, "Spent Rs.1500.00 On HDFC Bank Card XX1234 at Zomato. Avbl bal Rs.48500", epoch(2026, 11, 10)),
                enricher.enrich(3, 1, "AD-HDFCBK-S", null, "Spent Rs.499.00 On HDFC Bank Card XX1234 at Netflix. Avbl bal Rs.48001", epoch(2026, 11, 20, 10, 0)),
                enricher.enrich(4, 1, "AD-HDFCBK-S", null, "Spent Rs.499.00 On HDFC Bank Card XX1234 at Netflix. Avbl bal Rs.47502", epoch(2026, 11, 20, 10, 4)),
                enricher.enrich(5, 2, "JD-LICIND-S", null, "LIC Policy No 504478000 premium due Rs.15,000 due on 19 Dec 2026.", epoch(2026, 11, 25)),
                enricher.enrich(6, 3, "TX-SWIGGY-S", null, "Swiggy Instamart: Use 6363 to access your account.", epoch(2026, 11, 29, 12, 2)),
                enricher.enrich(7, 4, "+919000000002", "Alex", "Are we still meeting at 6pm?", epoch(2026, 11, 29, 11, 50)),
                enricher.enrich(8, 5, "+919000000009", null, "Airtel Warning: SPAM | Instant loan offer click now", epoch(2026, 11, 29, 11, 0)),
            )
            store.upsertAll(messages)

            // 1. Faceted FTS5 BM25 search
            val ftsHits = store.search(SearchFilter(query = "Swiggy", categories = setOf(SmsCategory.TRANSACTION)))
            assertEquals(2, ftsHits.size)

            // 2. Finance-locked privacy boundary
            val lockedHits = store.search(SearchFilter(query = "HDFC", excludeFinanceLocked = true))
            assertTrue(lockedHits.isEmpty())

            // 3. Deterministic NL-to-SQL Answer Card ("How much did I spend on HDFC last month?")
            val planner = LocalQueryPlanner(store)
            val spendAns = planner.ask("How much did I spend on HDFC last month?", nowMillis = now)
            assertNotNull(spendAns.answerCard)
            assertEquals("₹1,000.00", spendAns.answerCard!!.primaryValue)
            assertEquals(listOf(1L), spendAns.answerCard!!.sourceMessageIds)

            // 4. OTP natural query
            val otpAns = planner.ask("OTPs from today", nowMillis = now)
            assertEquals("6363", otpAns.answerCard?.primaryValue)

            // 5. LIC policy reminder query
            val billAns = planner.ask("LIC policy number", nowMillis = now)
            assertEquals("504478000", billAns.answerCard?.primaryValue)

            // 6. Modern Expense Dashboard (MoM trend, category breakdown, duplicate charge & spike insights)
            val dashboard = store.buildExpenseDashboard(currency = "INR", nowMillis = now)
            assertEquals(2498.0, dashboard.currentMonthSpend, 0.01)
            assertEquals(1000.0, dashboard.previousMonthSpend, 0.01)
            assertEquals(2, dashboard.monthlyTrend.size)
            assertTrue(dashboard.categoryBreakdown.any { it.category == ExpenseCategory.FOOD_DINING })
            assertTrue(dashboard.insights.any { it.id == "insight-mom-spike" })
            assertTrue(dashboard.insights.any { it.id.startsWith("insight-dup-") })
            assertEquals(1, dashboard.accounts.size)
            assertEquals(47502.0, dashboard.accounts.first().latestBalance!!, 0.01)

            // 7. Glance Prioritized Digest (OTP first, Personal second, excludes old >48h & SPAM, caps at top 3)
            val digest = store.buildPrioritizedDigest(nowMillis = now, maskFinanceAmounts = true)
            assertTrue(digest.size <= 3)
            assertEquals(DigestPriority.URGENT_OTP, digest.first().priority)
            assertEquals("6363", digest.first().otpCode)
            assertTrue(digest.none { it.messageId == 8L })
            assertTrue(digest.none { it.messageId == 1L }) // Oct 15 transaction is >48h old
            assertTrue(digest.none { it.messageId == 4L }) // Nov 20 transaction is >48h old

            // Recent unread financial alert (<48h) DOES appear masked
            val recentTx = enricher.enrich(9, 6, "AD-HDFCBK-S", null, "Spent Rs.250.00 On HDFC Bank Card XX1234 at Uber. Avbl bal Rs.47252", epoch(2026, 11, 29, 10, 0))
            val digestWithRecentTx = DigestPrioritizer.build(messages + recentTx, nowMillis = now, maskFinanceAmounts = true)
            assertTrue(digestWithRecentTx.size <= 3)
            assertTrue(digestWithRecentTx.any { it.priority == DigestPriority.FINANCIAL_ALERT && it.summary.contains("*****") })

            // 8. Robust search: time-phrase stripping, brand-scoped OTP, and facet-only filtering
            val lastMonthHdfc = planner.ask("HDFC last month", nowMillis = now)
            assertTrue(lastMonthHdfc.messages.any { it.id == 1L })
            val swiggyOtp = planner.ask("Swiggy OTP", nowMillis = now)
            assertEquals("6363", swiggyOtp.answerCard?.primaryValue)
            val facetOnly = planner.ask("", nowMillis = now, baseFilter = SearchFilter(hasOtpOnly = true))
            assertTrue(facetOnly.messages.any { it.otp?.code == "6363" })

            // 9. Intelligence intents: bank balances, top merchants, subscriptions, biggest expense
            val balAns = planner.ask("Bank balances", nowMillis = now)
            assertEquals("₹47,502.00", balAns.answerCard?.primaryValue)

            val topMerchantAns = planner.ask("Top merchants this month", nowMillis = now)
            assertNotNull(topMerchantAns.answerCard)
            assertTrue(topMerchantAns.answerCard!!.primaryValue.contains("Zomato"))

            val subsAns = planner.ask("My subscriptions", nowMillis = now)
            assertNotNull(subsAns.answerCard)
            assertTrue(subsAns.answerCard!!.subtitle.contains("Netflix"))

            val biggestAns = planner.ask("Biggest expense this month", nowMillis = now)
            assertEquals("₹1,500.00", biggestAns.answerCard?.primaryValue)

            // 10. SmartReplyEngine suggests contextual replies for Personal SMS and skips automated SMS
            val personalReplies = dev.opensms.core.classifier.SmartReplyEngine.suggestReplies(messages[6])
            assertTrue(personalReplies.isNotEmpty())
            val otpReplies = dev.opensms.core.classifier.SmartReplyEngine.suggestReplies(messages[5])
            assertTrue(otpReplies.isEmpty())
        }
    }
}
