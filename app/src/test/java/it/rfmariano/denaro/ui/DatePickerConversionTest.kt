package it.rfmariano.denaro.ui

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class DatePickerConversionTest {
    @Test
    fun localDateRoundTripIsTimezoneIndependentAcrossWestAndEastOffsets() {
        val original = LocalDate.of(2026, 6, 15)
        val utcMillis = original.toDatePickerUtcMillis()

        // Converting straight from UTC picker millis to LocalDate never shifts days in any zone.
        assertEquals(original, utcPickerMillisToLocalDate(utcMillis))

        // Epoch round-trips across Americas (UTC-5), Pacific/Kiritimati (UTC+14), and UTC-12.
        for (zoneId in listOf("America/New_York", "America/Los_Angeles", "Pacific/Kiritimati", "Etc/GMT+12", "UTC")) {
            val zone = ZoneId.of(zoneId)
            val noonEpoch = utcPickerMillisToLocalNoonMillis(utcMillis, zone)
            val reopenedUtcMillis = epochMillisToDatePickerUtcMillis(noonEpoch, zone)
            assertEquals("Zone $zoneId shifted date", original, utcPickerMillisToLocalDate(reopenedUtcMillis))
        }
    }
}
