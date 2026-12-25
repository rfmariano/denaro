package it.rfmariano.denaro.quickentry

import android.content.Context
import android.content.Intent
import android.os.Bundle
import it.rfmariano.denaro.MainActivity
import kotlinx.serialization.Serializable

enum class QuickEntryAction {
    INCOME,
    EXPENSE,
    TRANSFER,
    BORROW,
    LEND,
}

@Serializable
data class QuickEntryPrefill(
    val amount: String? = null,
    val description: String? = null,
    val accountQuery: String? = null,
    val destinationAccountQuery: String? = null,
    val categoryQuery: String? = null,
    val counterpartyQuery: String? = null,
    val currencyHint: String? = null,
    val occurredAtMillis: Long? = null,
    val scheduled: Boolean = false,
) {
    val isEmpty: Boolean
        get() = amount == null &&
            description == null &&
            accountQuery == null &&
            destinationAccountQuery == null &&
            categoryQuery == null &&
            counterpartyQuery == null &&
            currencyHint == null &&
            occurredAtMillis == null &&
            !scheduled
}

data class ParsedQuickEntry(
    val action: QuickEntryAction,
    val prefill: QuickEntryPrefill? = null,
)

data class QuickEntryRequest(
    val id: Long,
    val action: QuickEntryAction,
    val prefill: QuickEntryPrefill? = null,
)

object QuickEntryIntent {
    private const val ACTION_PREFIX = "it.rfmariano.denaro.action.QUICK_ENTRY."
    private const val MIME_TEXT_PLAIN = "text/plain"

    fun create(context: Context, action: QuickEntryAction): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_PREFIX + action.name)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun parse(intent: Intent?): QuickEntryAction? = parseAction(intent?.action)

    fun parsePayload(intent: Intent?): ParsedQuickEntry? {
        if (intent == null) return null
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null
        val action = intent.action
        val mimeType = intent.type
        val isPlainTextShare = action == Intent.ACTION_SEND && isPlainTextMimeType(mimeType)
        val sharedText = if (isPlainTextShare) {
            safeExtraText(intent, Intent.EXTRA_TEXT)
                ?: intent.clipData
                    ?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)
                    ?.text
                    ?.toString()
                    ?.takeIf(String::isNotBlank)
        } else {
            null
        }
        val sharedSubject = if (isPlainTextShare) {
            safeExtraText(intent, Intent.EXTRA_SUBJECT)
        } else {
            null
        }
        return parsePayload(
            action = action,
            dataUri = intent.data?.toString(),
            mimeType = mimeType,
            sharedText = sharedText,
            sharedSubject = sharedSubject,
        )
    }

    private fun safeExtraText(intent: Intent, key: String): String? = runCatching {
        intent.getStringExtra(key)?.takeIf(String::isNotBlank)
            ?: intent.getCharSequenceExtra(key)?.toString()?.takeIf(String::isNotBlank)
    }.getOrNull()

    internal fun parsePayload(
        action: String?,
        dataUri: String? = null,
        mimeType: String? = null,
        sharedText: String? = null,
        sharedSubject: String? = null,
    ): ParsedQuickEntry? {
        parseAction(action)?.let { return ParsedQuickEntry(it) }
        return when (action) {
            Intent.ACTION_VIEW -> DeepLinkParser.parseUriString(dataUri)
            Intent.ACTION_SEND -> {
                if (isPlainTextMimeType(mimeType)) {
                    SharedTextParser.parse(text = sharedText, subject = sharedSubject)
                } else {
                    null
                }
            }

            else -> null
        }
    }

    private fun isPlainTextMimeType(mimeType: String?): Boolean {
        val baseType = mimeType?.substringBefore(';')?.trim() ?: return false
        return baseType.equals(MIME_TEXT_PLAIN, ignoreCase = true)
    }

    internal fun parseAction(action: String?): QuickEntryAction? {
        val actionName = action?.takeIf { it.startsWith(ACTION_PREFIX) }
            ?.removePrefix(ACTION_PREFIX)
            ?: return null
        return runCatching { QuickEntryAction.valueOf(actionName) }.getOrNull()
    }

    fun clear(intent: Intent): Intent = Intent(intent).apply {
        action = null
        data = null
        type = null
        clipData = null
        runCatching {
            removeExtra(Intent.EXTRA_TEXT)
            removeExtra(Intent.EXTRA_SUBJECT)
        }.onFailure {
            replaceExtras(null as Bundle?)
        }
    }
}
