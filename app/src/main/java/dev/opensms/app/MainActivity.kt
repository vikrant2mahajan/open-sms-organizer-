package dev.opensms.app

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.provider.Settings
import android.provider.Telephony
import androidx.core.content.ContextCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import dev.opensms.app.data.AppAppearanceSettings
import dev.opensms.app.data.ContactEntry
import dev.opensms.app.data.HygieneWorker
import dev.opensms.app.data.OpenSmsRepository
import dev.opensms.app.data.SimOption
import dev.opensms.app.telephony.BiometricLockHelper
import dev.opensms.app.telephony.OtpNotificationManager
import dev.opensms.app.telephony.RoleSmsHelper
import dev.opensms.app.ui.screens.ConversationScreen
import dev.opensms.app.ui.screens.ExpenseDashboardScreen
import dev.opensms.app.ui.screens.InboxScreen
import dev.opensms.app.ui.screens.RemindersScreen
import dev.opensms.app.ui.screens.SearchScreen
import dev.opensms.app.ui.screens.SettingsScreen
import dev.opensms.app.ui.theme.OpenSmsTheme
import dev.opensms.core.classifier.SmsHygieneEngine
import dev.opensms.core.model.ExpenseDashboard
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import dev.opensms.core.search.DigestPrioritizer
import dev.opensms.core.search.ExpenseDashboardBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : FragmentActivity() {
    private var roleRefreshTick by mutableIntStateOf(0)
    private var lastKnownReadSms = false
    private var lastKnownReadContacts = false
    private var lastKnownDefaultRole = false
    private var onNavigateBackHandler: (() -> Boolean)? = null
    private var pendingComposeRecipient by mutableStateOf<String?>(null)
    private var pendingComposeBody by mutableStateOf("")
    private var pendingOpenThreadId by mutableStateOf<Long?>(null)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val refreshRunnable = Runnable { roleRefreshTick++ }
    private var smsObserverRegistered = false

    private val smsContentObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            mainHandler.removeCallbacks(refreshRunnable)
            mainHandler.postDelayed(refreshRunnable, 750L)
        }
    }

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

    private val contactsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            roleRefreshTick++
        } else {
            openAppSettings()
        }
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
        add(Manifest.permission.READ_PHONE_STATE)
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
        lastKnownReadContacts = repo.hasReadContactsPermission()
        lastKnownDefaultRole = RoleSmsHelper.isDefaultSmsApp(this)
        handleIncomingIntent(intent)

        setContent {
            var appearance by remember { mutableStateOf(repo.getAppearanceSettings()) }
            OpenSmsTheme(
                themeMode = appearance.themeMode,
                fontScale = appearance.fontScale,
            ) {
                OpenSmsRoot(
                    activity = this,
                    repo = repo,
                    appearance = appearance,
                    onUpdateAppearance = { updated ->
                        appearance = updated
                        repo.saveAppearanceSettings(updated)
                    },
                    roleRefreshTick = roleRefreshTick,
                    initialComposeRecipient = pendingComposeRecipient,
                    initialComposeBody = pendingComposeBody,
                    initialOpenThreadId = pendingOpenThreadId,
                    onConsumeInitialIntent = {
                        pendingComposeRecipient = null
                        pendingComposeBody = ""
                        pendingOpenThreadId = null
                    },
                    onRegisterBackHandler = { handler -> onNavigateBackHandler = handler },
                    onCopyOtp = { code -> copySensitiveOtp(code) },
                    onRequestSmsPermissions = { requestSmsPermissions() },
                    onRequestContactsPermission = {
                        runCatching { contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS) }
                            .onFailure { openAppSettings() }
                    },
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val threadId = intent.getLongExtra(OtpNotificationManager.EXTRA_THREAD_ID, -1L)
        if (threadId > 0L) {
            pendingOpenThreadId = threadId
        }
        val data = intent.data
        if (data != null && data.scheme in setOf("sms", "smsto", "mms", "mmsto")) {
            val recipient = data.schemeSpecificPart.orEmpty().substringBefore('?').trim()
            if (recipient.isNotEmpty()) {
                pendingComposeRecipient = recipient
                pendingComposeBody = intent.getStringExtra("sms_body")
                    ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: ""
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!smsObserverRegistered &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        ) {
            runCatching {
                contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, smsContentObserver)
                smsObserverRegistered = true
            }
        }
    }

    override fun onStop() {
        super.onStop()
        mainHandler.removeCallbacks(refreshRunnable)
        if (smsObserverRegistered) {
            runCatching { contentResolver.unregisterContentObserver(smsContentObserver) }
            smsObserverRegistered = false
        }
    }

    override fun onResume() {
        super.onResume()
        val nowReadSms = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED
        val nowReadContacts = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        val nowDefaultRole = RoleSmsHelper.isDefaultSmsApp(this)
        if (nowReadSms != lastKnownReadSms || nowReadContacts != lastKnownReadContacts || nowDefaultRole != lastKnownDefaultRole) {
            lastKnownReadSms = nowReadSms
            lastKnownReadContacts = nowReadContacts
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
    appearance: AppAppearanceSettings,
    onUpdateAppearance: (AppAppearanceSettings) -> Unit,
    roleRefreshTick: Int,
    initialComposeRecipient: String?,
    initialComposeBody: String,
    initialOpenThreadId: Long?,
    onConsumeInitialIntent: () -> Unit,
    onRegisterBackHandler: ((() -> Boolean)?) -> Unit,
    onCopyOtp: (String) -> Unit,
    onRequestSmsPermissions: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRequestDefaultSms: () -> Unit,
) {
    var messages by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
    var pinnedThreadIds by remember { mutableStateOf(repo.getPinnedThreadIds()) }
    var dismissedDigestIds by remember { mutableStateOf(repo.getDismissedDigestIds()) }
    var syncProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showComposeDialog by remember { mutableStateOf(false) }
    var confirmDeleteActiveThread by remember { mutableStateOf(false) }
    var composeRecipient by remember { mutableStateOf("") }
    var composeBody by remember { mutableStateOf("") }
    var activeThread by remember { mutableStateOf<SmsMessage?>(null) }
    var financeLockEnabled by remember { mutableStateOf(repo.isFinanceBiometricEnabled()) }
    var hygienePolicy by remember { mutableStateOf(repo.getHygienePolicy()) }
    val hasReadSms = remember(roleRefreshTick) { repo.hasReadSmsPermission() }
    val hasReadContacts = remember(roleRefreshTick) { repo.hasReadContactsPermission() }
    val isDefaultSmsApp = remember(roleRefreshTick) { RoleSmsHelper.isDefaultSmsApp(activity) }
    val activeSims = remember(roleRefreshTick) { repo.getActiveSims() }
    val hygieneEligibleCount = remember(messages, hygienePolicy) {
        runCatching { SmsHygieneEngine.findCleanupCandidates(messages, hygienePolicy).size }.getOrDefault(0)
    }

    LaunchedEffect(initialComposeRecipient, initialComposeBody) {
        if (!initialComposeRecipient.isNullOrBlank()) {
            composeRecipient = initialComposeRecipient
            composeBody = initialComposeBody
            showComposeDialog = true
            onConsumeInitialIntent()
        }
    }

    LaunchedEffect(initialOpenThreadId, messages) {
        if (initialOpenThreadId != null && messages.isNotEmpty()) {
            val match = messages.firstOrNull { it.threadId == initialOpenThreadId }
            if (match != null) {
                activeThread = match
                onConsumeInitialIntent()
            }
        }
    }

    LaunchedEffect(activeThread, showSearch, showSettings, showComposeDialog, selectedTab) {
        onRegisterBackHandler {
            when {
                showComposeDialog -> {
                    showComposeDialog = false
                    true
                }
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
        pinnedThreadIds = repo.getPinnedThreadIds()
        syncProgress = null
    }

    LaunchedEffect(activeThread?.threadId) {
        val thread = activeThread ?: return@LaunchedEffect
        val hasUnread = messages.any { it.threadId == thread.threadId && !it.isRead }
        if (hasUnread) {
            val refreshed = withContext(Dispatchers.IO) {
                repo.markThreadRead(thread.threadId, isRead = true)
                repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
            }
            messages = refreshed
        }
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
    val digestCards = remember(messages, financeLockEnabled, dismissedDigestIds, appearance.showSmartDigest) {
        if (!appearance.showSmartDigest) {
            emptyList()
        } else {
            runCatching {
                DigestPrioritizer.build(
                    messages = messages,
                    maxItems = 3,
                    maskFinanceAmounts = financeLockEnabled,
                    dismissedIds = dismissedDigestIds,
                )
            }.getOrDefault(emptyList())
        }
    }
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
                    if (activeThread != null) {
                        IconButton(onClick = { confirmDeleteActiveThread = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Delete thread")
                        }
                    } else {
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
        floatingActionButton = {
            if (activeThread == null && !showSearch && !showSettings && selectedTab == 0) {
                FloatingActionButton(
                    onClick = {
                        composeRecipient = ""
                        composeBody = ""
                        showComposeDialog = true
                    },
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = "New message")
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
                    messages
                        .filter { it.threadId == threadRoot.threadId }
                        .sortedBy { it.timestampMillis }
                        .ifEmpty { listOf(threadRoot) }
                }
                ConversationScreen(
                    messages = threadMessages,
                    activeSims = activeSims,
                    onCopyOtp = { code ->
                        onCopyOtp(code)
                        scope.launch { snackbarHostState.showSnackbar("Copied OTP $code") }
                    },
                    onToggleStarMessage = { msgId ->
                        scope.launch {
                            val refreshed = withContext(Dispatchers.IO) {
                                repo.toggleStarMessage(msgId)
                                repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                            }
                            messages = refreshed
                        }
                    },
                    onDeleteMessage = { msgId ->
                        scope.launch {
                            val (deletedSystemRows, refreshed) = withContext(Dispatchers.IO) {
                                val rows = repo.deleteMessagePermanently(msgId)
                                rows to repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                            }
                            messages = refreshed
                            if (refreshed.none { it.threadId == threadRoot.threadId }) {
                                activeThread = null
                            }
                            val feedback = if (deletedSystemRows > 0 || isDefaultSmsApp) {
                                "Message deleted"
                            } else {
                                "Removed from index (set Open SMS as default to delete from system SMS)"
                            }
                            snackbarHostState.showSnackbar(feedback)
                        }
                    },
                    onSendReply = { text, subId ->
                        scope.launch {
                            val refreshed = withContext(Dispatchers.IO) {
                                repo.sendReply(threadRoot.address, threadRoot.threadId, text, subscriptionId = subId)
                                repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                            }
                            messages = refreshed
                        }
                    },
                    modifier = mod,
                )
            }
            showSettings -> SettingsScreen(
                isDefaultSmsApp = isDefaultSmsApp,
                hasReadContacts = hasReadContacts,
                financeLockEnabled = financeLockEnabled,
                appearance = appearance,
                hygienePolicy = hygienePolicy,
                hygieneEligibleCount = hygieneEligibleCount,
                onRequestDefaultSms = onRequestDefaultSms,
                onRequestContactsPermission = onRequestContactsPermission,
                onUpdateAppearance = onUpdateAppearance,
                onToggleFinanceLock = { enabled ->
                    financeLockEnabled = enabled
                    repo.setFinanceBiometricEnabled(enabled)
                },
                onUpdateHygienePolicy = { policy ->
                    hygienePolicy = policy
                    repo.saveHygienePolicy(policy)
                },
                onRunAutoCleanNow = {
                    scope.launch {
                        val (result, refreshed) = withContext(Dispatchers.IO) {
                            val r = repo.runHygieneCleanup()
                            r to repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                        }
                        messages = refreshed
                        val feedback = when {
                            result.removedCount == 0 -> "Nothing to clean"
                            result.systemDeletedRows > 0 || isDefaultSmsApp ->
                                "Cleaned ${result.removedCount} message${if (result.removedCount == 1) "" else "s"}"
                            else ->
                                "Removed ${result.removedCount} from index (set Open SMS as default to delete from system SMS)"
                        }
                        snackbarHostState.showSnackbar(feedback)
                    }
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
                pinnedThreadIds = pinnedThreadIds,
                digestCards = digestCards,
                hasReadSms = hasReadSms,
                isDefaultSmsApp = isDefaultSmsApp,
                syncProgress = syncProgress,
                swipeRightAction = appearance.swipeRightAction,
                swipeLeftAction = appearance.swipeLeftAction,
                onRequestSmsPermissions = onRequestSmsPermissions,
                onOpenAppSettings = onOpenAppSettings,
                onRequestDefaultSms = onRequestDefaultSms,
                onCopyOtp = { code ->
                    onCopyOtp(code)
                    scope.launch { snackbarHostState.showSnackbar("Copied OTP $code") }
                },
                onSelectMessage = { activeThread = it },
                onOpenDigestCard = { card ->
                    messages.firstOrNull { it.id == card.messageId }?.let { activeThread = it }
                },
                onDismissDigestCard = { msgId ->
                    repo.dismissFromDigest(msgId)
                    dismissedDigestIds = repo.getDismissedDigestIds()
                },
                onDisableDigest = {
                    onUpdateAppearance(appearance.copy(showSmartDigest = false))
                    scope.launch { snackbarHostState.showSnackbar("Smart Digest hidden (re-enable anytime in Settings)") }
                },
                onTogglePinThread = { threadId ->
                    val pinned = repo.togglePinThread(threadId)
                    pinnedThreadIds = repo.getPinnedThreadIds()
                    scope.launch {
                        snackbarHostState.showSnackbar(if (pinned) "Thread pinned" else "Thread unpinned")
                    }
                },
                onToggleStarMessage = { msgId ->
                    scope.launch {
                        val (starred, refreshed) = withContext(Dispatchers.IO) {
                            val s = repo.toggleStarMessage(msgId)
                            s to repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                        }
                        messages = refreshed
                        snackbarHostState.showSnackbar(if (starred) "Starred" else "Removed star")
                    }
                },
                onToggleArchiveThread = { threadId ->
                    scope.launch {
                        val (archived, refreshed) = withContext(Dispatchers.IO) {
                            val a = repo.toggleArchiveThread(threadId)
                            a to repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                        }
                        messages = refreshed
                        snackbarHostState.showSnackbar(if (archived) "Thread archived" else "Thread unarchived")
                    }
                },
                onMarkThreadRead = { threadId, markRead ->
                    scope.launch {
                        val refreshed = withContext(Dispatchers.IO) {
                            repo.markThreadRead(threadId, isRead = markRead)
                            repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                        }
                        messages = refreshed
                    }
                },
                onMoveSenderCategory = { msg, category ->
                    scope.launch {
                        val refreshed = withContext(Dispatchers.IO) {
                            repo.setSenderCategoryOverride(msg.address, category)
                            repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                        }
                        messages = refreshed
                        val senderLabel = msg.contactName ?: msg.normalizedEntity
                        val label = if (category == SmsCategory.SPAM) "Blocked $senderLabel" else "Moved $senderLabel to ${category.name.lowercase().replaceFirstChar { it.uppercase() }}"
                        snackbarHostState.showSnackbar(label)
                    }
                },
                onDeleteThreads = { threadIds ->
                    scope.launch {
                        val (deletedSystemRows, refreshed) = withContext(Dispatchers.IO) {
                            val rows = repo.deleteThreads(threadIds)
                            rows to repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                        }
                        messages = refreshed
                        val feedback = if (deletedSystemRows > 0 || isDefaultSmsApp) {
                            if (threadIds.size == 1) "Thread deleted" else "Deleted ${threadIds.size} threads"
                        } else {
                            "Removed from index (set Open SMS as default to delete from system SMS)"
                        }
                        snackbarHostState.showSnackbar(feedback)
                    }
                },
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

        if (confirmDeleteActiveThread && activeThread != null) {
            val threadToDelete = activeThread!!
            AlertDialog(
                onDismissRequest = { confirmDeleteActiveThread = false },
                title = { Text("Delete conversation?") },
                text = {
                    Text(
                        if (isDefaultSmsApp) {
                            "This permanently deletes all messages with ${threadToDelete.contactName ?: threadToDelete.normalizedEntity}."
                        } else {
                            "This removes the conversation from Open SMS. Set Open SMS as default to also delete from system SMS."
                        },
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmDeleteActiveThread = false
                            activeThread = null
                            scope.launch {
                                val (deletedSystemRows, refreshed) = withContext(Dispatchers.IO) {
                                    val rows = repo.deleteThread(threadToDelete.threadId)
                                    rows to repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                                }
                                messages = refreshed
                                val feedback = if (deletedSystemRows > 0 || isDefaultSmsApp) {
                                    "Conversation deleted"
                                } else {
                                    "Removed from index (set Open SMS as default to delete from system SMS)"
                                }
                                snackbarHostState.showSnackbar(feedback)
                            }
                        },
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteActiveThread = false }) {
                        Text("Cancel")
                    }
                },
            )
        }

        if (showComposeDialog) {
            ComposeSmsDialog(
                initialRecipient = composeRecipient,
                initialBody = composeBody,
                activeSims = activeSims,
                hasReadContacts = hasReadContacts,
                onQueryContacts = { query ->
                    withContext(Dispatchers.IO) { repo.queryContacts(query) }
                },
                onRequestContactsPermission = onRequestContactsPermission,
                onDismiss = { showComposeDialog = false },
                onSend = { recipient, body, subId ->
                    showComposeDialog = false
                    scope.launch {
                        val (sent, refreshed) = withContext(Dispatchers.IO) {
                            val out = repo.sendReply(recipient.trim(), 0L, body, subscriptionId = subId)
                            out to repo.search(dev.opensms.core.model.SearchFilter(limit = 2000))
                        }
                        messages = refreshed
                        activeThread = sent
                        snackbarHostState.showSnackbar("Sent to ${recipient.trim()}")
                    }
                },
            )
        }
    }
}

@Composable
private fun ComposeSmsDialog(
    initialRecipient: String,
    initialBody: String,
    activeSims: List<SimOption>,
    hasReadContacts: Boolean,
    onQueryContacts: suspend (String) -> List<ContactEntry>,
    onRequestContactsPermission: () -> Unit,
    onDismiss: () -> Unit,
    onSend: (recipient: String, body: String, subscriptionId: Int?) -> Unit,
) {
    var recipient by remember(initialRecipient) { mutableStateOf(initialRecipient) }
    var selectedContactName by remember(initialRecipient) { mutableStateOf<String?>(null) }
    var body by remember(initialBody) { mutableStateOf(initialBody) }
    var selectedSubId by remember(activeSims) { mutableStateOf(activeSims.firstOrNull()?.subscriptionId) }
    var suggestions by remember { mutableStateOf<List<ContactEntry>>(emptyList()) }

    LaunchedEffect(recipient, hasReadContacts, selectedContactName) {
        if (!hasReadContacts || selectedContactName != null) {
            suggestions = emptyList()
        } else {
            suggestions = onQueryContacts(recipient)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Message") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = recipient,
                    onValueChange = {
                        recipient = it
                        selectedContactName = null
                    },
                    label = { Text(if (hasReadContacts) "Name or phone number" else "Phone number") },
                    supportingText = selectedContactName?.let { name -> { Text(name) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!hasReadContacts) {
                    TextButton(onClick = onRequestContactsPermission) {
                        Text("Allow Contacts to pick recipients")
                    }
                } else if (suggestions.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp),
                    ) {
                        LazyColumn {
                            items(suggestions, key = { "${it.name}|${it.phoneNumber}" }) { contact ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            recipient = contact.phoneNumber
                                            selectedContactName = contact.name
                                            suggestions = emptyList()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text(
                                        text = contact.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = contact.phoneNumber,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
                if (activeSims.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        activeSims.forEach { sim ->
                            FilterChip(
                                selected = selectedSubId == sim.subscriptionId,
                                onClick = { selectedSubId = sim.subscriptionId },
                                label = { Text(sim.displayName) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Message") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSend(recipient, body, selectedSubId) },
                enabled = recipient.isNotBlank() && body.isNotBlank(),
            ) {
                Text("Send")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
