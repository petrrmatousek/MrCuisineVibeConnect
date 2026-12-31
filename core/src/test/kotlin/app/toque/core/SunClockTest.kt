package app.toque.core

import app.toque.core.time.SunClock
import app.toque.core.time.ZoneLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

class SunClockTest {
    private fun at(zone: String, y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
        Calendar.getInstance(TimeZone.getTimeZone(zone)).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    /** Lever et coucher des éphémérides publiées, à quelques minutes près. */
    @Test fun sunriseAndSunsetMatchTheAlmanac() {
        fun check(zone: String, y: Int, m: Int, d: Int, rise: Pair<Int, Int>, set: Pair<Int, Int>) {
            val day = SunClock.day(at(zone, y, m, d, 15), TimeZone.getTimeZone(zone))!!
            for ((got, want) in listOf(day.riseMs to rise, day.setMs to set)) {
                val off = abs(got - at(zone, y, m, d, want.first, want.second)) / 60_000
                assertTrue("$zone $y-$m-$d : écart de $off min", off <= 4)
            }
        }
        check("Europe/Prague", 2026, 12, 31, 8 to 1, 16 to 9)
        check("Europe/Prague", 2026, 6, 21, 4 to 52, 21 to 15)
        check("Europe/Paris", 2026, 3, 20, 6 to 55, 19 to 3)
        // Dans l'hémisphère sud, l'été est en décembre.
        val reunion = SunClock.day(at("Indian/Reunion", 2026, 12, 21, 12), TimeZone.getTimeZone("Indian/Reunion"))!!
        assertTrue(reunion.setMs - reunion.riseMs > 13 * 3_600_000L)
    }

    @Test fun darkFollowsTheSunThenFixedHoursWhenThePlaceIsUnknown() {
        val prague = TimeZone.getTimeZone("Europe/Prague")
        assertTrue(SunClock.dark(at("Europe/Prague", 2026, 12, 31, 16, 30), prague))
        assertFalse(SunClock.dark(at("Europe/Prague", 2026, 12, 31, 15, 30), prague))
        assertTrue(SunClock.dark(at("Europe/Prague", 2026, 12, 31, 7, 30), prague))
        // La même heure en juin : il fait jour.
        assertFalse(SunClock.dark(at("Europe/Prague", 2026, 6, 21, 20, 30), prague))
        val utc = TimeZone.getTimeZone("UTC")
        assertFalse(SunClock.knows("UTC"))
        assertNull(SunClock.day(at("UTC", 2026, 6, 21, 12), utc))
        assertEquals(listOf(true, false, false, true), listOf(6, 7, 19, 20).map { SunClock.dark(at("UTC", 2026, 6, 21, it), utc) })
        for (zone in ZoneLookup.COMMON - "UTC") {
            assertTrue(zone, SunClock.knows(zone))
            assertTrue(zone, SunClock.day(at(zone, 2026, 3, 20, 12), TimeZone.getTimeZone(zone)) != null)
        }
    }
}
