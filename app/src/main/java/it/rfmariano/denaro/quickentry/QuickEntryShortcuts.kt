package it.rfmariano.denaro.quickentry

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import it.rfmariano.denaro.R
import it.rfmariano.denaro.data.finance.QuickEntryActionUsage

object QuickEntryShortcuts {
    internal val DEFAULT_ORDER: List<QuickEntryAction> = listOf(
        QuickEntryAction.EXPENSE,
        QuickEntryAction.INCOME,
        QuickEntryAction.TRANSFER,
        QuickEntryAction.BORROW,
        QuickEntryAction.LEND,
    )

    fun rankActions(usage: QuickEntryActionUsage?): List<QuickEntryAction> {
        if (usage == null) return DEFAULT_ORDER
        return DEFAULT_ORDER.sortedWith(
            compareByDescending<QuickEntryAction> { usage.recentCount(it) }
                .thenByDescending { usage.totalCount(it) }
                .thenBy { DEFAULT_ORDER.indexOf(it) },
        )
    }

    @Synchronized
    fun publishDefaultsIfMissing(context: Context) {
        runCatching {
            if (ShortcutManagerCompat.getDynamicShortcuts(context).isEmpty()) {
                publish(context, DEFAULT_ORDER)
            }
        }
    }

    @Synchronized
    fun publish(
        context: Context,
        orderedActions: List<QuickEntryAction> = DEFAULT_ORDER,
    ) {
        runCatching {
            val allBuilt = orderedActions
                .distinct()
                .mapIndexed { rank, action -> buildShortcut(context, action, rank) }
            val maxCount = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
                .coerceAtLeast(1)
            ShortcutManagerCompat.setDynamicShortcuts(context, allBuilt.take(maxCount))
            // Keep any pinned shortcuts in sync with the current localized labels/icons.
            val pinnedIds = ShortcutManagerCompat.getShortcuts(
                context,
                ShortcutManagerCompat.FLAG_MATCH_PINNED,
            ).mapTo(HashSet()) { it.id }
            if (pinnedIds.isNotEmpty()) {
                val pinnedUpdates = allBuilt.filter { it.id in pinnedIds }
                if (pinnedUpdates.isNotEmpty()) {
                    ShortcutManagerCompat.updateShortcuts(context, pinnedUpdates)
                }
            }
        }
    }

    fun reportUsed(context: Context, action: QuickEntryAction) {
        runCatching {
            ShortcutManagerCompat.reportShortcutUsed(context, shortcutId(action))
        }
    }

    internal fun shortcutId(action: QuickEntryAction): String = when (action) {
        QuickEntryAction.EXPENSE -> "quick_expense"
        QuickEntryAction.INCOME -> "quick_income"
        QuickEntryAction.TRANSFER -> "quick_transfer"
        QuickEntryAction.BORROW -> "quick_debt"
        QuickEntryAction.LEND -> "quick_credit"
    }

    private fun buildShortcut(
        context: Context,
        action: QuickEntryAction,
        rank: Int,
    ): ShortcutInfoCompat {
        val spec = action.shortcutSpec()
        return ShortcutInfoCompat.Builder(context, shortcutId(action))
            .setShortLabel(context.getString(spec.shortLabel))
            .setLongLabel(context.getString(spec.longLabel))
            .setIcon(IconCompat.createWithResource(context, spec.icon))
            .setIntent(QuickEntryIntent.create(context, action))
            .setRank(rank)
            .build()
    }

    private fun QuickEntryActionUsage.recentCount(action: QuickEntryAction): Long = when (action) {
        QuickEntryAction.INCOME -> recentIncomeCount
        QuickEntryAction.EXPENSE -> recentExpenseCount
        QuickEntryAction.TRANSFER -> recentTransferCount
        QuickEntryAction.BORROW -> recentBorrowCount
        QuickEntryAction.LEND -> recentLendCount
    }

    private fun QuickEntryActionUsage.totalCount(action: QuickEntryAction): Long = when (action) {
        QuickEntryAction.INCOME -> totalIncomeCount
        QuickEntryAction.EXPENSE -> totalExpenseCount
        QuickEntryAction.TRANSFER -> totalTransferCount
        QuickEntryAction.BORROW -> totalBorrowCount
        QuickEntryAction.LEND -> totalLendCount
    }

    private data class ShortcutSpec(
        @param:StringRes val shortLabel: Int,
        @param:StringRes val longLabel: Int,
        @param:DrawableRes val icon: Int,
    )

    private fun QuickEntryAction.shortcutSpec(): ShortcutSpec = when (this) {
        QuickEntryAction.EXPENSE -> ShortcutSpec(
            shortLabel = R.string.shortcut_expense_short,
            longLabel = R.string.shortcut_expense_long,
            icon = R.drawable.ic_shortcut_expense,
        )

        QuickEntryAction.INCOME -> ShortcutSpec(
            shortLabel = R.string.shortcut_income_short,
            longLabel = R.string.shortcut_income_long,
            icon = R.drawable.ic_shortcut_income,
        )

        QuickEntryAction.TRANSFER -> ShortcutSpec(
            shortLabel = R.string.shortcut_transfer_short,
            longLabel = R.string.shortcut_transfer_long,
            icon = R.drawable.ic_shortcut_transfer,
        )

        QuickEntryAction.BORROW -> ShortcutSpec(
            shortLabel = R.string.shortcut_debt_short,
            longLabel = R.string.shortcut_debt_long,
            icon = R.drawable.ic_shortcut_debt,
        )

        QuickEntryAction.LEND -> ShortcutSpec(
            shortLabel = R.string.shortcut_credit_short,
            longLabel = R.string.shortcut_credit_long,
            icon = R.drawable.ic_shortcut_credit,
        )
    }
}
