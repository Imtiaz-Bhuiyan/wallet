package app.imtiaz.wallet.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.imtiaz.wallet.BuildConfig
import app.imtiaz.wallet.MainActivity
import app.imtiaz.wallet.WalletApplication
import app.imtiaz.wallet.core.model.CaptureStatus
import app.imtiaz.wallet.data.repository.CaptureRepository
import app.imtiaz.wallet.widget.WalletWidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Non-exported receiver handling Approve and Reject actions from Auto Capture notifications.
 *
 * Security & correctness invariants:
 * - Declared with android:exported="false" and removed completely in the Standard edition manifest.
 * - Validates both Intent action and captureId before touching the database.
 * - Runs asynchronously via goAsync() + IO coroutine without blocking the main thread.
 * - Re-checks strict approval safety right before posting; never guesses an account or posts an
 *   ambiguous/duplicate/transfer capture. Uses CaptureRepository's Mutex + Room idempotency.
 */
class CaptureNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (!BuildConfig.AUTO_CAPTURE_ENABLED) return
        val action = intent?.action ?: return
        if (action != ACTION_APPROVE_CAPTURE && action != ACTION_REJECT_CAPTURE) return
        val captureId = intent.getLongExtra(EXTRA_CAPTURE_ID, -1L)
        if (captureId <= 0L) return

        val app = context.applicationContext as? WalletApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handleAction(context.applicationContext, app, action, captureId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    internal suspend fun handleAction(
        context: Context,
        app: WalletApplication,
        action: String,
        captureId: Long
    ): ActionExecutionOutcome {
        val db = app.container.database
        val captureRepo = app.container.captureRepository

        return when (action) {
            ACTION_REJECT_CAPTURE -> {
                val item = db.autoCaptureDao().getCapturedById(captureId)
                if (item != null && item.status in REVIEWABLE_STATUSES) {
                    captureRepo.rejectCapture(captureId)
                }
                WalletNotifications.cancelCaptureNotification(context, captureId)
                WalletWidgetRefresher.refreshAll(context)
                ActionExecutionOutcome.REJECTED
            }

            ACTION_APPROVE_CAPTURE -> {
                val item = db.autoCaptureDao().getCapturedById(captureId)
                if (item == null) {
                    WalletNotifications.cancelCaptureNotification(context, captureId)
                    return ActionExecutionOutcome.MISSING
                }
                if (item.status == CaptureStatus.APPROVED || item.status == CaptureStatus.AUTO_ADDED) {
                    // Already posted — strictly idempotent, just clear notification
                    WalletNotifications.cancelCaptureNotification(context, captureId)
                    return ActionExecutionOutcome.ALREADY_APPROVED
                }
                if (item.status !in REVIEWABLE_STATUSES) {
                    WalletNotifications.cancelCaptureNotification(context, captureId)
                    return ActionExecutionOutcome.NOT_REVIEWABLE
                }

                val accountsById = db.accountDao().getAllAccountsSync().associateBy { it.id }
                val eligibility = CaptureRepository.evaluateBulkApproveEligibility(item, accountsById)
                if (!eligibility.eligible) {
                    // Never guess when unsafe: hand off to the review/edit sheet for this exact capture.
                    openCaptureReviewInApp(context, captureId)
                    return ActionExecutionOutcome.REQUIRES_MANUAL_REVIEW
                }

                val txId = runCatching { captureRepo.approveCapture(captureId) }.getOrNull()
                if (txId != null) {
                    WalletNotifications.cancelCaptureNotification(context, captureId)
                    WalletWidgetRefresher.refreshAll(context)
                    ActionExecutionOutcome.APPROVED
                } else {
                    openCaptureReviewInApp(context, captureId)
                    ActionExecutionOutcome.REQUIRES_MANUAL_REVIEW
                }
            }

            else -> ActionExecutionOutcome.IGNORED
        }
    }

    private fun openCaptureReviewInApp(context: Context, captureId: Long) {
        val editIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(WalletNotifications.captureDeepLink(captureId)),
            context,
            MainActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        runCatching { context.startActivity(editIntent) }
    }

    enum class ActionExecutionOutcome {
        APPROVED,
        ALREADY_APPROVED,
        REJECTED,
        REQUIRES_MANUAL_REVIEW,
        MISSING,
        NOT_REVIEWABLE,
        IGNORED
    }

    companion object {
        const val ACTION_APPROVE_CAPTURE = "app.imtiaz.wallet.action.APPROVE_CAPTURE"
        const val ACTION_REJECT_CAPTURE = "app.imtiaz.wallet.action.REJECT_CAPTURE"
        const val EXTRA_CAPTURE_ID = "extra_capture_id"

        val REVIEWABLE_STATUSES = setOf(
            CaptureStatus.PENDING,
            CaptureStatus.DUPLICATE,
            CaptureStatus.NEEDS_CLARIFICATION
        )
    }
}
