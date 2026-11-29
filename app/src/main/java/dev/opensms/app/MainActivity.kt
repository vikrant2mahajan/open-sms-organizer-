package dev.opensms.app

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import dev.opensms.app.data.HygieneWorker
import dev.opensms.app.data.OpenSmsRepository
import dev.opensms.app.telephony.BiometricLockHelper
import dev.opensms.app.telephony.RoleSmsHelper
import dev.opensms.app.ui.screens.ConversationScreen
import dev.opensms.app.ui.screens.ExpenseDashboardScreen
import dev.opensms.app.ui.screens.InboxScreen
import dev.opensms.app.ui.screens.RemindersScreen
import dev.opensms.app.ui.screens.SearchScreen
import dev.opensms.app.ui.screens.SettingsScreen
import dev.opensms.app.ui.theme.OpenSmsTheme
import dev.opensms.core.model.ExpenseDashboard
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import dev.opensms.core.search.ExpenseDashboardBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : FragmentActivity() {
    private var roleRefreshTick by mutableIntStateOf(0)
    private var lastKnownReadSms = false
    private var lastKnownDefaultRole = false
    private var onNavigateBackHandler: (() -> Boolean)? = null

    private val backPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val handled = onNavigateBackHandler?.invoke() == true
            if (!handled) {
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        }
    }

    private val defaultSmsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        roleRefreshTick++
    }

    private val smsPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val granted = results[Manifest.permission.READ_SMS] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            roleRefreshTick++
        } else {
            // Android 13-15 may silently deny READ_SMS for sideloaded APKs;
            // fall back to the system Default SMS App (ROLE_SMS) dialog or App Settings.
            val roleIntent = runCatching {
                RoleSmsHelper.createRequestDefaultSmsIntent(this)
            }.getOrNull()
            if (roleIntent != null) {
                runCatching { defaultSmsLauncher.launch(roleIntent) }
                    .onFailure { openAppSettings() }
            } else {
                openAppSettings()
            }
        }
    }

    private fun requiredRuntimePermissions(): Array<String> = buildList {
        add(Manifest.permission.READ_SMS)
        add(Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    private fun openAppSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
            startActivity(intent)
        }
    }

    private fun requestSmsPermissions() {
        val intent = runCatching {
            RoleSmsHelper.createRequestDefaultSmsIntent(this)
        }.getOrNull()
        // If user already denied READ_SMS (or Android restricted sideloaded SMS),
        // shouldShowRequestPermissionRationale is false after first denial;
        // try runtime request first, and callback automatically falls back to ROLE_SMS / App Settings.
        runCatching {
            smsPermissionsLauncher.launch(requiredRuntimePermissions())
        }.onFailure {
            if (intent != null) {
                runCatching { defaultSmsLauncher.launch(intent) }.onFailure { openAppSettings() }
            } else {
                openAppSettings()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, backPressedCallback)

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val trace = throwable.stackTraceToString().take(2000)
                getSharedPreferences("opensms_prefs", MODE_PRIVATE)
                    .edit()
                    .putString("last_crash_trace", trace)
                    .commit()
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }

        val repo = OpenSmsRepository(applicationContext)
        runCatching { HygieneWorker.schedule(applicationContext) }

        lastKnownReadSms = repo.hasReadSmsPermission()
        lastKnownDefaultRole = RoleSmsHelper.isDefaultSmsApp(this)

        setContent {
            OpenSmsTheme {
                OpenSmsRoot(
                    activity = this,
                    repo = repo,
                    roleRefreshTick = roleRefreshTick,
                    onRegisterBackHandler = { handler -> onNavigateBackHandler = handler },
                    onCopyOtp = { code -> copySensitiveOtp(code) },
                    onRequestSmsPermissions = { requestSmsPermissions() },
                    onOpenAppSettings = { openAppSettings() },
                    onRequestDefaultSms = {
                        val intent = runCatching {
                            RoleSmsHelper.createRequestDefaultSmsIntent(this)
                        }.getOrNull()
                        if (intent != null) {
                            runCatching { defaultSmsLauncher.launch(intent) }
                        } else {
                            requestSmsPermissions()
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val nowReadSms = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED
        val nowDefaultRole = RoleSmsHelper.isDefaultSmsApp(this)
        if (nowReadSms != lastKnownReadSms || nowDefaultRole != lastKnownDefaultRole) {
            lastKnownReadSms = nowReadSms
            lastKnownDefaultRole = nowDefaultRole
            roleRefreshTick++
        }
    }

    private fun copySensitiveOtp(code: String) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenSmsRoot(
    activity: FragmentActivity,
    repo: OpenSmsRepository,
    roleRefreshTick: Int,
    onRegisterBackHandler: ((() -> Boolean)?) -> Unit,
    onCopyOtp: (String) -> Unit,
    onRequestSmsPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRequestDefaultSms: () -> Unit,
) {
    var messages by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
    var syncProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var activeThread by remember { mutableStateOf<SmsMessage?>(null) }
    var financeLockEnabled by remember { mutableStateOf(repo.isFinanceBiometricEnabled()) }
    var hygienePolicy by remember { mutableStateOf(repo.getHygienePolicy()) }
    val hasReadSms = remember(roleRefreshTick) { repo.hasReadSmsPermission() }
    val isDefaultSmsApp = remember(roleRefreshTick) { RoleSmsHelper.isDefaultSmsApp(activity) }

    LaunchedEffect(activeThread, showSearch, showSettings, selectedTab) {
        onRegisterBackHandler {
            when {
                activeThread != null -> {
                    activeThread = null
                    true
                }
                showSearch -> {
                    showSearch = false
                    true
                }
                showSettings -> {
                    showSettings = false
                    true
                }
                selectedTab != 0 -> {
                    selectedTab = 0
                    true
                }
                else -> false
            }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(roleRefreshTick) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                repo.syncFromTelephony { indexed, total ->
                    activity.runOnUiThread {
                        syncProgress = indexed to total
                    }
                }
            }.getOrElse { emptyList() }
        }
        messages = loaded
        syncProgress = null
    }

    val dashboard = remember(messages) {
        runCatching {
            ExpenseDashboardBuilder.build(
                messages = messages.filter { it.category == SmsCategory.TRANSACTION },
                currency = "INR",
            )
        }.getOrElse {
            ExpenseDashboard(
                currency = "INR",
                currentMonthSpend = 0.0,
                previousMonthSpend = 0.0,
                monthOverMonthDeltaPercent = null,
                monthlyTrend = emptyList(),
                categoryBreakdown = emptyList(),
                accounts = emptyList(),
                insights = emptyList(),
            )
        }
    }
    val reminders = remember(messages) { messages.mapNotNull { it.reminder } }
    val backupFile = remember { File(activity.filesDir, "opensms-backup.opensms.enc") }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (activeThread != null || showSearch || showSettings) {
                        IconButton(
                            onClick = {
                                activeThread = null
                                showSearch = false
                                showSettings = false
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                title = {
                    Text(
                        when {
                            activeThread != null -> activeThread!!.contactName ?: activeThread!!.normalizedEntity
                            showSettings -> "Settings"
                            showSearch -> "Search & Ask"
                            selectedTab == 0 -> "Open SMS"
                            selectedTab == 1 -> "Expenses"
                            else -> "Reminders"
                        },
                    )
                },
                actions = {
                    if (activeThread == null) {
                        IconButton(
                            onClick = {
                                showSettings = false
                                showSearch = !showSearch
                            },
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = "Search & Ask")
                        }
                        IconButton(
                            onClick = {
                                showSearch = false
                                showSettings = !showSettings
                            },
                        ) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (activeThread == null && !showSettings) {
                NavigationBar {
                    NavigationBarItem(
                        selected = !showSearch && selectedTab == 0,
                        onClick = {
                            showSearch = false
                            selectedTab = 0
                        },
                        icon = { Icon(Icons.Outlined.Inbox, contentDescription = "Inbox") },
                        label = { Text("Inbox") },
                    )
                    NavigationBarItem(
                        selected = !showSearch && selectedTab == 1,
                        onClick = {
                            showSearch = false
                            selectedTab = 1
                        },
                        icon = { Icon(Icons.Outlined.AccountBalanceWallet, contentDescription = "Expenses") },
                        label = { Text("Expenses") },
                    )
                    NavigationBarItem(
                        selected = !showSearch && selectedTab == 2,
                        onClick = {
                            showSearch = false
                            selectedTab = 2
                        },
                        icon = { Icon(Icons.Outlined.EventNote, contentDescription = "Reminders") },
                        label = { Text("Reminders") },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val mod = Modifier.padding(padding)
        when {
            activeThread != null -> {
                val threadRoot = activeThread!!
                val threadMessages = remember(messages, threadRoot.threadId) {
                    repo.getThreadMessages(threadRoot.threadId).ifEmpty { listOf(threadRoot) }
                }
                ConversationScreen(
                    messages = threadMessages,
                    onCopyOtp = { code ->
                        onCopyOtp(code)
                        scope.launch { snackbarHostState.showSnackbar("Copied OTP $code") }
                    },
                    onSendReply = { text ->
                        repo.sendReply(threadRoot.address, threadRoot.threadId, text)
                        messages = repo.syncFromTelephony()
                    },
                    modifier = mod,
                )
            }
            showSettings -> SettingsScreen(
                isDefaultSmsApp = RoleSmsHelper.isDefaultSmsApp(activity),
                financeLockEnabled = financeLockEnabled,
                hygienePolicy = hygienePolicy,
                onRequestDefaultSms = onRequestDefaultSms,
                onToggleFinanceLock = { enabled ->
                    financeLockEnabled = enabled
                    repo.setFinanceBiometricEnabled(enabled)
                },
                onUpdateHygienePolicy = { policy ->
                    hygienePolicy = policy
                    repo.saveHygienePolicy(policy)
                },
                onExportBackup = { pass ->
                    runCatching { repo.exportEncryptedBackup(pass.toCharArray(), backupFile) }
                        .onSuccess { count ->
                            scope.launch { snackbarHostState.showSnackbar("Backed up $count SMS (AES-256-GCM)") }
                        }
                        .onFailure { err ->
                            scope.launch { snackbarHostState.showSnackbar("Backup failed: ${err.message}") }
                        }
                },
                onRestoreBackup = { pass ->
                    runCatching { repo.restoreEncryptedBackup(backupFile, pass.toCharArray()) }
                        .onSuccess { summary ->
                            messages = repo.syncFromTelephony()
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    "Restored ${summary.importedCount} new (${summary.skippedDuplicates} duplicates skipped)",
                                )
                            }
                        }
                        .onFailure {
                            scope.launch { snackbarHostState.showSnackbar("Restore failed: wrong passphrase or missing file") }
                        }
                },
                onRebuildIndex = {
                    scope.launch {
                        val rebuilt = withContext(Dispatchers.IO) {
                            repo.rebuildIndex()
                        }
                        messages = rebuilt
                        snackbarHostState.showSnackbar("Rebuilt ${repo.indexModeName()} index (${rebuilt.size} SMS)")
                    }
                },
                modifier = mod,
            )
            showSearch -> SearchScreen(
                onAsk = { q, filter ->
                    withContext(Dispatchers.IO) {
                        repo.ask(q, financeLocked = financeLockEnabled, baseFilter = filter)
                    }
                },
                onSelectMessage = { activeThread = it },
                modifier = mod,
            )
            selectedTab == 0 -> InboxScreen(
                messages = messages,
                hasReadSms = hasReadSms,
                isDefaultSmsApp = isDefaultSmsApp,
                syncProgress = syncProgress,
                onRequestSmsPermissions = onRequestSmsPermissions,
                onOpenAppSettings = onOpenAppSettings,
                onRequestDefaultSms = onRequestDefaultSms,
                onCopyOtp = { code ->
                    onCopyOtp(code)
                    scope.launch { snackbarHostState.showSnackbar("Copied OTP $code") }
                },
                onSelectMessage = { activeThread = it },
                modifier = mod,
            )
            selectedTab == 1 -> ExpenseDashboardScreen(
                dashboard = dashboard,
                requireBiometricToReveal = financeLockEnabled,
                onRequestBiometricReveal = { onGranted ->
                    if (BiometricLockHelper.canAuthenticate(activity)) {
                        BiometricLockHelper.authenticate(
                            activity = activity,
                            onSuccess = onGranted,
                            onError = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        )
                    } else {
                        onGranted()
                    }
                },
                modifier = mod,
            )
            else -> RemindersScreen(reminders = reminders, modifier = mod)
        }
    }
}
