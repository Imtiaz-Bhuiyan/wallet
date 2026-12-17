package app.imtiaz.wallet.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.imtiaz.wallet.WalletApplication
import app.imtiaz.wallet.core.model.CaptureStatus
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

            val extras = sbn.notification?.extras ?: return@launch
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

            val outcome = app.container.captureRepository.processIncomingNotification(
                notificationKey = sbn.key,
                packageName = pkg,
                title = title,
                text = text,
                bigText = bigText,
                postTimeMs = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
            )

            if (outcome.storedCaptureId != null) {
                val prefs = app.container.preferencesRepository.current()
                when (outcome.status) {
                    CaptureStatus.AUTO_ADDED -> {
                        WalletWidgetRefresher.refreshAll(applicationContext)
                        WalletNotifications.notifyAutoCaptured(
                            context = applicationContext,
                            privateMode = prefs.privateNotifications,
                            autoAdded = true,
                            detail = outcome.summary
                        )
                    }
                    CaptureStatus.PENDING, CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION -> {
                        WalletNotifications.notifyAutoCaptured(
                            context = applicationContext,
                            privateMode = prefs.privateNotifications,
                            autoAdded = false,
                            detail = outcome.summary
                        )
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

        fun isPermissionGranted(context: Context): Boolean {
            val cn = ComponentName(context, WalletNotificationListenerService::class.java)
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            return flat.split(":").any { it.equals(cn.flattenToString(), ignoreCase = true) }
        }
    }
}
