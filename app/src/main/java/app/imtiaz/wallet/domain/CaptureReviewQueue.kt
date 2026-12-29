package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.CapturedNotificationEntity
import app.imtiaz.wallet.core.model.CaptureStatus

/**
 * Typed deep link parser for `wallet://open/...` links from widgets and notifications.
 */
sealed class WalletDeepLink {
    data object Home : WalletDeepLink()
    data object AddExpense : WalletDeepLink()
    data object AddIncome : WalletDeepLink()
    data object AutoCaptureInbox : WalletDeepLink()
    data class ReviewCapture(val captureId: Long) : WalletDeepLink()
    data object Budgets : WalletDeepLink()
    data object Expenses : WalletDeepLink()
    data object Goals : WalletDeepLink()
    data object Recurring : WalletDeepLink()
    data object Updates : WalletDeepLink()

    companion object {
        fun parse(rawPath: String?): WalletDeepLink? {
            val cleaned = rawPath?.trim()?.trim('/')?.takeIf { it.isNotEmpty() } ?: return null
            if (cleaned.startsWith("capture/", ignoreCase = true)) {
                val id = cleaned.substringAfter('/').substringBefore('/').toLongOrNull()
                return if (id != null && id > 0L) ReviewCapture(id) else AutoCaptureInbox
            }
            return when (cleaned.lowercase()) {
                "home" -> Home
                "add_expense" -> AddExpense
                "add_income" -> AddIncome
                "autocapture" -> AutoCaptureInbox
                "budgets" -> Budgets
                "expenses" -> Expenses
                "goals" -> Goals
                "recurring" -> Recurring
                "updates" -> Updates
                else -> null
            }
        }
    }
}

data class PendingCapturePromptState(
    val current: CapturedNotificationEntity,
    val position: Int,
    val totalWaiting: Int
)

/**
 * Pure domain queue controller for the in-app Auto Capture confirmation pop-up.
 *
 * Rules:
 * - Only prompts for unreviewed captures (`PENDING`, `DUPLICATE`, `NEEDS_CLARIFICATION`).
 * - Always presents oldest capture first (`createdAtEpochMs ASC`, then `timestampEpochMs ASC`, then `id ASC`).
 * - Never prompts while the app is locked behind PIN/biometric authentication.
 * - `snoozedIds` is session-only in memory ("Later"): it hides items for the current session without
 *   altering their persisted database status.
 */
object PendingCaptureQueue {
    val REVIEWABLE_STATUSES: Set<CaptureStatus> = setOf(
        CaptureStatus.PENDING,
        CaptureStatus.DUPLICATE,
        CaptureStatus.NEEDS_CLARIFICATION
    )

    fun reviewableSortedOldestFirst(
        captures: List<CapturedNotificationEntity>
    ): List<CapturedNotificationEntity> = captures
        .filter { it.status in REVIEWABLE_STATUSES }
        .sortedWith(
            compareBy<CapturedNotificationEntity> { it.createdAtEpochMs }
                .thenBy { it.timestampEpochMs }
                .thenBy { it.id }
        )

    fun nextPromptState(
        captures: List<CapturedNotificationEntity>,
        snoozedIds: Set<Long>,
        isAppLocked: Boolean
    ): PendingCapturePromptState? {
        if (isAppLocked) return null
        val waiting = reviewableSortedOldestFirst(captures)
            .filter { it.id !in snoozedIds }
        if (waiting.isEmpty()) return null
        return PendingCapturePromptState(
            current = waiting.first(),
            position = 1,
            totalWaiting = waiting.size
        )
    }
}
