package it.rfmariano.denaro.quickentry

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickEntryIntentTest {
    @Test
    fun parsesEverySupportedQuickEntryAction() {
        QuickEntryAction.entries.forEach { action ->
            assertEquals(
                action,
                QuickEntryIntent.parseAction(
                    "it.rfmariano.denaro.action.QUICK_ENTRY.${action.name}",
                ),
            )
            assertEquals(
                ParsedQuickEntry(action),
                QuickEntryIntent.parsePayload(
                    action = "it.rfmariano.denaro.action.QUICK_ENTRY.${action.name}",
                ),
            )
        }
    }

    @Test
    fun ignoresRegularAndUnknownActions() {
        assertNull(QuickEntryIntent.parseAction(null))
        assertNull(QuickEntryIntent.parseAction("android.intent.action.MAIN"))
        assertNull(QuickEntryIntent.parseAction("it.rfmariano.denaro.action.QUICK_ENTRY.UNKNOWN"))
        assertNull(QuickEntryIntent.parsePayload(action = Intent.ACTION_MAIN))
    }

    @Test
    fun dispatchesViewDeepLinks() {
        val parsed = QuickEntryIntent.parsePayload(
            action = Intent.ACTION_VIEW,
            dataUri = "denaro://expense?amount=14.50&description=Esselunga",
        )
        assertEquals(QuickEntryAction.EXPENSE, parsed?.action)
        assertEquals("14.50", parsed?.prefill?.amount)
        assertEquals("Esselunga", parsed?.prefill?.description)
    }

    @Test
    fun dispatchesPlainTextShareIntents() {
        val parsed = QuickEntryIntent.parsePayload(
            action = Intent.ACTION_SEND,
            mimeType = "text/plain; charset=utf-8",
            sharedText = "Paid €14.50 at Esselunga",
        )
        assertEquals(QuickEntryAction.EXPENSE, parsed?.action)
        assertEquals("14.50", parsed?.prefill?.amount)
        assertEquals("Esselunga", parsed?.prefill?.description)
        assertEquals("EUR", parsed?.prefill?.currencyHint)
    }

    @Test
    fun ignoresNonTextShareIntentsAndUnknownSchemes() {
        assertNull(
            QuickEntryIntent.parsePayload(
                action = Intent.ACTION_SEND,
                mimeType = "image/png",
                sharedText = "Paid €14.50 at Esselunga",
            ),
        )
        assertNull(
            QuickEntryIntent.parsePayload(
                action = Intent.ACTION_SEND,
                mimeType = "text/plain-custom",
                sharedText = "Paid €14.50 at Esselunga",
            ),
        )
        assertNull(
            QuickEntryIntent.parsePayload(
                action = Intent.ACTION_VIEW,
                dataUri = "https://example.com/expense?amount=10",
            ),
        )
    }
}
