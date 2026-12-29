package app.imtiaz.wallet.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.imtiaz.wallet.WalletApplication
import app.imtiaz.wallet.core.model.CaptureStatus
import app.imtiaz.wallet.domain.BankPackageRegistry
import app.imtiaz.wallet.domain.NotificationParserEngine
import app.imtiaz.wallet.widget.WalletWidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Privacy-safe in-memory status of the most recent notification seen from an approved app.
 * Never holds raw notification text, amounts, merchants, card numbers, or authentication codes.
 */
data class ListenerDiagnostic(
    val packageName: String,
    val timestampMs: Long,
    val outcomeLabel: String
)

/**
 * Real Android NotificationListenerService for local Auto Capture (Section 9).
 *
 * Privacy invariants:
 * - Filters by user-approved package BEFORE extracting notification content.
 * - Processes 100% locally on device; zero network transmissions.
 * - Never logs financial amounts, merchants, or authentication codes.
 * - Works independently even when MainActivity is not running.
 */
class WalletNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        // Never process our own notifications or ongoing system notifications
        if (pkg == applicationContext.packageName) return
        if (sbn.isOngoing) return

        val app = applicationContext as? WalletApplication ?: return

        serviceScope.launch {
            // Privacy gate FIRST: verify source package is user-approved BEFORE extracting notification text!
            if (!app.container.captureRepository.isApprovedPackageEnabled(pkg)) return@launch

            val notification = sbn.notification ?: return@launch
            val extras = notification.extras ?: return@launch

            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                .ifBlank { extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString().orEmpty() }
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
            val rawBigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
            val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { line -> line.isNotEmpty() } }
                .orEmpty()

            val expandedParts = buildList {
                if (rawBigText.isNotBlank() && rawBigText != text) add(rawBigText)
                textLines.forEach { line ->
                    if (line != text && line != rawBigText) add(line)
                }
                if (subText.isNotBlank() && subText != title && subText != text) add(subText)
            }
            val bigText = expandedParts.joinToString("\n").takeIf { it.isNotBlank() }

            // Skip generic notification group summaries (e.g. "2 new notifications") that carry no payment amount
            val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
            if (isGroupSummary && NotificationParserEngine.extractAmountAndCurrency("$title\n$text\n${bigText.orEmpty()}") == null) {
                return@launch
            }

            // When listening to Google Play Services as a companion for Google Wallet, strictly skip unrelated GMS system alerts
            if (pkg == BankPackageRegistry.GOOGLE_PLAY_SERVICES_PACKAGE &&
                !NotificationParserEngine.isLikelyGmsWalletNotification(title, text, bigText)
            ) {
                return@launch
            }

            val postTime = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
            val outcome = app.container.captureRepository.processIncomingNotification(
                notificationKey = sbn.key,
                packageName = pkg,
                title = title,
                text = text,
                bigText = bigText,
                postTimeMs = postTime
            )

            // Record a privacy-safe diagnostic label (never stores merchant, amount, or raw text)
            val safeLabel = when {
                outcome.status == CaptureStatus.AUTO_ADDED -> "Auto-added to ledger"
                outcome.status == CaptureStatus.PENDING -> "Queued in Review Inbox"
                outcome.status == CaptureStatus.DUPLICATE -> "Flagged as possible duplicate"
                outcome.status == CaptureStatus.NEEDS_CLARIFICATION -> "Queued for clarification"
                outcome.summary.contains("Sensitive", ignoreCase = true) -> "Sensitive/OTP alert dropped"
                outcome.summary.contains("duplicate", ignoreCase = true) -> "Duplicate skipped"
                outcome.summary.contains("disabled", ignoreCase = true) -> "Skipped (capture mode disabled)"
                else -> "Received alert (not a completed payment)"
            }
            _lastDiagnostic.value = ListenerDiagnostic(
                packageName = pkg,
                timestampMs = postTime,
                outcomeLabel = safeLabel
            )

            if (outcome.storedCaptureId != null) {
                val prefs = app.container.preferencesRepository.current()
                val captureId = outcome.storedCaptureId
                when (outcome.status) {
                    CaptureStatus.AUTO_ADDED -> {
                        WalletWidgetRefresher.refreshAll(applicationContext)
                        WalletNotifications.notifyAutoCaptured(
                            context = applicationContext,
                            privateMode = prefs.privateNotifications,
                            autoAdded = true,
                            detail = outcome.summary,
                            captureId = captureId
                        )
                    }
                    CaptureStatus.PENDING, CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION -> {
                        val db = app.container.database
                        val stored = db.autoCaptureDao().getCapturedById(captureId)
                        if (stored != null) {
                            val accountsById = db.accountDao().getAllAccountsSync().associateBy { it.id }
                            val eligibility = app.container.captureRepository.evaluateBulkApproveEligibility(stored, accountsById)
                            val accountName = stored.targetAccountId?.let { accountsById[it]?.name }
                            val categoryName = stored.suggestedCategoryId?.let { db.categoryDao().getById(it)?.name }
                            val sourceName = app.container.captureRepository.resolveApprovedBankApp(stored.packageName)?.displayName
                                ?: BankPackageRegistry.primaryLabel(stored.packageName)
                            val reviewReason = if (!eligibility.eligible) eligibility.reason else stored.reason.takeIf { it.isNotBlank() }
                            WalletNotifications.notifyCaptureNeedsReview(
                                context = applicationContext,
                                capture = stored,
                                canDirectApprove = eligibility.eligible,
                                suggestedAccountName = accountName,
                                suggestedCategoryName = categoryName,
                                sourceAppName = sourceName,
                                reviewReason = reviewReason,
                                privateMode = prefs.privateNotifications,
                                moneyConfig = prefs.moneyFormatConfig(respectPrivacy = false)
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        _isConnected.value = false
        super.onDestroy()
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastDiagnostic = MutableStateFlow<ListenerDiagnostic?>(null)
        val lastDiagnostic: StateFlow<ListenerDiagnostic?> = _lastDiagnostic.asStateFlow()

        fun isPermissionGranted(context: Context): Boolean {
            val cn = ComponentName(context, WalletNotificationListenerService::class.java)
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            return flat.split(":").any { it.equals(cn.flattenToString(), ignoreCase = true) }
        }

        fun requestRebindSafe(context: Context) {
            runCatching {
                requestRebind(ComponentName(context, WalletNotificationListenerService::class.java))
            }
        }
    }
}
