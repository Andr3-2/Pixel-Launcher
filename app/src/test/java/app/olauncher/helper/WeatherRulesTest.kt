package app.olauncher.helper

import app.olauncher.helper.WeatherRules.Condition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherRulesTest {

    @Test
    fun mapsWmoCodes() {
        assertEquals(Condition.CLEAR, WeatherRules.condition(0))
        assertEquals(Condition.PARTLY_CLOUDY, WeatherRules.condition(2))
        assertEquals(Condition.FOG, WeatherRules.condition(48))
        assertEquals(Condition.DRIZZLE, WeatherRules.condition(53))
        assertEquals(Condition.RAIN, WeatherRules.condition(63))
        assertEquals(Condition.SNOW, WeatherRules.condition(75))
        assertEquals(Condition.SNOW, WeatherRules.condition(86))
        assertEquals(Condition.SHOWERS, WeatherRules.condition(81))
        assertEquals(Condition.THUNDER, WeatherRules.condition(95))
        assertEquals(Condition.UNKNOWN, WeatherRules.condition(42))
    }

    @Test
    fun fahrenheitOnlyWhereItIsUsed() {
        assertTrue(WeatherRules.usesFahrenheit("US"))
        assertTrue(WeatherRules.usesFahrenheit("us"))
        assertFalse(WeatherRules.usesFahrenheit("PT"))
        assertFalse(WeatherRules.usesFahrenheit("BR"))
        assertFalse(WeatherRules.usesFahrenheit(""))
    }

    @Test
    fun roundsCoordinatesToAboutOneKilometre() {
        assertEquals(38.72, WeatherRules.roundCoordinate(38.7223), 1e-9)
        assertEquals(-9.14, WeatherRules.roundCoordinate(-9.1393), 1e-9)
    }

    @Test
    fun staleAfterHalfAnHourHiddenAfterSixHours() {
        val now = 10_000_000_000L
        assertFalse(WeatherRules.isStale(now - 29 * 60_000, now))
        assertTrue(WeatherRules.isStale(now - 31 * 60_000, now))
        assertFalse(WeatherRules.isTooOld(now - 5 * 3_600_000L, now))
        assertTrue(WeatherRules.isTooOld(now - 7 * 3_600_000L, now))
        // A clock set back makes old data look new: treat it as stale
        assertTrue(WeatherRules.isStale(now + 60_000, now))
    }
}
