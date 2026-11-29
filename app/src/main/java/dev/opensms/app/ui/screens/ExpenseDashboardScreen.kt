package dev.opensms.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opensms.core.model.ExpenseDashboard
import dev.opensms.core.model.MonthlySpend

@Composable
fun ExpenseDashboardScreen(
    dashboard: ExpenseDashboard,
    requireBiometricToReveal: Boolean = false,
    onRequestBiometricReveal: ((onGranted: () -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Privacy-first: masked by default until tapped (and biometrically authenticated when enabled)
    var revealed by remember { mutableStateOf(false) }

    fun toggleReveal() {
        if (revealed) {
            revealed = false
        } else if (requireBiometricToReveal && onRequestBiometricReveal != null) {
            onRequestBiometricReveal { revealed = true }
        } else {
            revealed = true
        }
    }

    fun formatAmount(amount: Double): String =
        if (revealed) "₹${"%,.0f".format(amount)}" else "••••••"

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("This Month's Spend", style = MaterialTheme.typography.labelLarge)
                        IconButton(onClick = { toggleReveal() }) {
                            Icon(
                                imageVector = if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (revealed) "Mask amounts" else "Reveal amounts",
                            )
                        }
                    }
                    Text(
                        text = formatAmount(dashboard.currentMonthSpend),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    dashboard.monthOverMonthDeltaPercent?.let { delta ->
                        val sign = if (delta >= 0) "+" else ""
                        Text(
                            text = "$sign${"%.1f".format(delta)}% vs last month",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        if (dashboard.monthlyTrend.isNotEmpty()) {
            item {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Month-on-Month Trend", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(12.dp))
                        MonthlyBarChart(dashboard.monthlyTrend)
                    }
                }
            }
        }

        if (dashboard.accounts.isNotEmpty()) {
            item {
                Text("Accounts & Balances", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(dashboard.accounts, key = { "${it.institution}-${it.accountLast4}" }) { acct ->
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${acct.institution} · XX${acct.accountLast4}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${acct.recentTransactionCount} recent transaction${if (acct.recentTransactionCount == 1) "" else "s"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = acct.latestBalance?.let { formatAmount(it) } ?: "—",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        if (dashboard.insights.isNotEmpty()) {
            item {
                Text("Smart Suggestions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(dashboard.insights, key = { it.id }) { insight ->
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(insight.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(2.dp))
                        Text(insight.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (dashboard.categoryBreakdown.isNotEmpty()) {
            item {
                Text("By Category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            items(dashboard.categoryBreakdown, key = { it.category.name }) { cat ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(cat.category.displayName, style = MaterialTheme.typography.bodyMedium)
                        Text(formatAmount(cat.totalAmount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { (cat.sharePercent / 100.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthlyBarChart(trend: List<MonthlySpend>) {
    val barColor = MaterialTheme.colorScheme.primary
    val maxVal = (trend.maxOfOrNull { it.totalDebit } ?: 1.0).coerceAtLeast(1.0)
    Column {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp),
        ) {
            val count = trend.size.coerceAtLeast(1)
            val slotW = size.width / count
            val barW = (slotW * 0.5f).coerceAtMost(48f)
            trend.forEachIndexed { idx, item ->
                val h = ((item.totalDebit / maxVal) * size.height).toFloat().coerceAtLeast(6f)
                val x = idx * slotW + (slotW - barW) / 2f
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(10f, 10f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            trend.forEach {
                Text(it.yearMonth.takeLast(2), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
