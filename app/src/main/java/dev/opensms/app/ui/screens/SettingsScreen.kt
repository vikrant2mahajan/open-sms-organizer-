package dev.opensms.app.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.opensms.core.classifier.HygienePolicy

@Composable
fun SettingsScreen(
    isDefaultSmsApp: Boolean,
    financeLockEnabled: Boolean,
    hygienePolicy: HygienePolicy,
    onRequestDefaultSms: () -> Unit,
    onToggleFinanceLock: (Boolean) -> Unit,
    onUpdateHygienePolicy: (HygienePolicy) -> Unit,
    onExportBackup: (String) -> Unit,
    onRestoreBackup: (String) -> Unit,
    onRebuildIndex: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var backupDialogMode by remember { mutableStateOf<String?>(null) }
    var passphrase by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Messaging Role", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isDefaultSmsApp) {
                            "Open SMS is your default SMS app."
                        } else {
                            "Set Open SMS as your default SMS app to organize incoming messages and enable replies."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!isDefaultSmsApp) {
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onRequestDefaultSms) {
                            Text("Set as Default SMS App")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Rules & Safety", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    SettingToggleRow(
                        title = "Auto-delete read OTPs after 24h",
                        subtitle = "Opt-in. Starred and unread OTPs are never deleted.",
                        checked = hygienePolicy.autoDeleteReadOtpAfterHours != null,
                        onCheckedChange = { enabled ->
                            onUpdateHygienePolicy(
                                hygienePolicy.copy(autoDeleteReadOtpAfterHours = if (enabled) 24 else null),
                            )
                        },
                    )
                    SettingToggleRow(
                        title = "Auto-delete Promotions after 30 days",
                        subtitle = "Opt-in. Starred promotions are always preserved.",
                        checked = hygienePolicy.autoDeletePromotionsAfterDays != null,
                        onCheckedChange = { enabled ->
                            onUpdateHygienePolicy(
                                hygienePolicy.copy(autoDeletePromotionsAfterDays = if (enabled) 30 else null),
                            )
                        },
                    )
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Data & Privacy", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    SettingToggleRow(
                        title = "Biometric lock for Expenses",
                        subtitle = "Require fingerprint/PIN before revealing balances.",
                        checked = financeLockEnabled,
                        onCheckedChange = onToggleFinanceLock,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { backupDialogMode = "export" }) {
                            Text("Encrypted Backup")
                        }
                        OutlinedButton(onClick = { backupDialogMode = "restore" }) {
                            Text("Restore")
                        }
                    }
                    OutlinedButton(onClick = onRebuildIndex) {
                        Text("Rebuild Search Index")
                    }
                }
            }
        }

        item {
            Text(
                text = "Open SMS · Zero-Internet Core · GPL-3.0-or-later",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    backupDialogMode?.let { mode ->
        AlertDialog(
            onDismissRequest = {
                backupDialogMode = null
                passphrase = ""
            },
            title = { Text(if (mode == "export") "Create AES-256 Backup" else "Restore Encrypted Backup") },
            text = {
                Column {
                    Text("Enter your backup passphrase (never stored on device).")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        placeholder = { Text("Passphrase") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = passphrase.isNotBlank(),
                    onClick = {
                        val p = passphrase
                        backupDialogMode = null
                        passphrase = ""
                        if (mode == "export") onExportBackup(p) else onRestoreBackup(p)
                    },
                ) {
                    Text(if (mode == "export") "Export" else "Restore")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        backupDialogMode = null
                        passphrase = ""
                    },
                ) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
