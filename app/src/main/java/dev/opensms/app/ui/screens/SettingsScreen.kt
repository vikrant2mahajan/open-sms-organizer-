package dev.opensms.app.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import dev.opensms.app.data.AppAppearanceSettings
import dev.opensms.app.data.FontScalePreset
import dev.opensms.app.data.SwipeAction
import dev.opensms.app.data.ThemeMode
import dev.opensms.core.classifier.HygienePolicy

@Composable
fun SettingsScreen(
    isDefaultSmsApp: Boolean,
    hasReadContacts: Boolean,
    financeLockEnabled: Boolean,
    appearance: AppAppearanceSettings,
    hygienePolicy: HygienePolicy,
    hygieneEligibleCount: Int,
    onRequestDefaultSms: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onUpdateAppearance: (AppAppearanceSettings) -> Unit,
    onToggleFinanceLock: (Boolean) -> Unit,
    onUpdateHygienePolicy: (HygienePolicy) -> Unit,
    onRunAutoCleanNow: () -> Unit,
    onExportBackup: (String) -> Unit,
    onRestoreBackup: (String) -> Unit,
    onRebuildIndex: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var backupDialogMode by remember { mutableStateOf<String?>(null) }
    var passphrase by remember { mutableStateOf("") }
    var confirmAutoClean by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Permissions & Role", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (isDefaultSmsApp) {
                            "Open SMS is your default SMS app."
                        } else {
                            "Set Open SMS as your default SMS app to organize incoming messages, delete from system SMS, and enable replies."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!isDefaultSmsApp) {
                        Button(onClick = onRequestDefaultSms) {
                            Text("Set as Default SMS App")
                        }
                    }
                    HorizontalDivider()
                    Text(
                        text = if (hasReadContacts) {
                            "Contacts access granted — phone numbers resolve to saved contact names."
                        } else {
                            "Grant Contacts permission to show real contact names and pick contacts when composing."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!hasReadContacts) {
                        OutlinedButton(onClick = onRequestContactsPermission) {
                            Text("Grant Contacts Permission")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Appearance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                    Text("Theme", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = appearance.themeMode == mode,
                                onClick = { onUpdateAppearance(appearance.copy(themeMode = mode)) },
                                label = { Text(mode.label) },
                            )
                        }
                    }

                    Text("Font Size", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FontScalePreset.entries.forEach { preset ->
                            FilterChip(
                                selected = appearance.fontScale == preset,
                                onClick = { onUpdateAppearance(appearance.copy(fontScale = preset)) },
                                label = { Text(preset.label) },
                            )
                        }
                    }

                    HorizontalDivider()
                    SettingToggleRow(
                        title = "Show Smart Digest in Inbox",
                        subtitle = "Optional top 3 recent alerts (last 48h & upcoming bills only).",
                        checked = appearance.showSmartDigest,
                        onCheckedChange = { enabled ->
                            onUpdateAppearance(appearance.copy(showSmartDigest = enabled))
                        },
                    )
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Swipe Actions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                    Text("Swipe Right (→)", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SwipeAction.entries.forEach { action ->
                            FilterChip(
                                selected = appearance.swipeRightAction == action,
                                onClick = { onUpdateAppearance(appearance.copy(swipeRightAction = action)) },
                                label = { Text(action.label) },
                            )
                        }
                    }

                    Text("Swipe Left (←)", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SwipeAction.entries.forEach { action ->
                            FilterChip(
                                selected = appearance.swipeLeftAction == action,
                                onClick = { onUpdateAppearance(appearance.copy(swipeLeftAction = action)) },
                                label = { Text(action.label) },
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Auto-Clean Rules", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Runs automatically every 24h in the background. Starred and unread OTPs are always protected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Text("Auto-delete read OTPs", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val otpOptions = listOf(null to "Off", 24 to "24h", 72 to "3d", 168 to "7d")
                        otpOptions.forEach { (hours, label) ->
                            FilterChip(
                                selected = hygienePolicy.autoDeleteReadOtpAfterHours == hours,
                                onClick = {
                                    onUpdateHygienePolicy(hygienePolicy.copy(autoDeleteReadOtpAfterHours = hours))
                                },
                                label = { Text(label) },
                            )
                        }
                    }

                    Text("Auto-delete Promotions", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val promoOptions = listOf(null to "Off", 7 to "7d", 30 to "30d", 90 to "90d")
                        promoOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = hygienePolicy.autoDeletePromotionsAfterDays == days,
                                onClick = {
                                    onUpdateHygienePolicy(hygienePolicy.copy(autoDeletePromotionsAfterDays = days))
                                },
                                label = { Text(label) },
                            )
                        }
                    }

                    Text("Auto-delete Spam", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val spamOptions = listOf(null to "Off", 7 to "7d", 30 to "30d")
                        spamOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = hygienePolicy.autoDeleteSpamAfterDays == days,
                                onClick = {
                                    onUpdateHygienePolicy(hygienePolicy.copy(autoDeleteSpamAfterDays = days))
                                },
                                label = { Text(label) },
                            )
                        }
                    }

                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (hygieneEligibleCount > 0) {
                                "$hygieneEligibleCount message${if (hygieneEligibleCount == 1) "" else "s"} ready to clean"
                            } else {
                                "No messages match current rules"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                        )
                        OutlinedButton(
                            enabled = hygieneEligibleCount > 0,
                            onClick = { confirmAutoClean = true },
                        ) {
                            Text("Clean Now")
                        }
                    }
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

    if (confirmAutoClean) {
        AlertDialog(
            onDismissRequest = { confirmAutoClean = false },
            title = { Text("Run Auto-Clean now?") },
            text = {
                Text(
                    if (isDefaultSmsApp) {
                        "This will permanently delete $hygieneEligibleCount old message(s) matching your Auto-Clean rules. Starred messages are untouched."
                    } else {
                        "This will remove $hygieneEligibleCount message(s) from Open SMS. Set Open SMS as default to also delete them from system SMS."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAutoClean = false
                        onRunAutoCleanNow()
                    },
                ) {
                    Text("Clean", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAutoClean = false }) {
                    Text("Cancel")
                }
            },
        )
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
