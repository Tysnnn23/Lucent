package app.lucent.launcher.weather

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The answers read here are what Open-Meteo really sent, trimmed of fields that are not read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenMeteoTest {
    private val forecast = """
        {"latitude":45.755363,"longitude":4.852546,"generationtime_ms":0.27,"utc_offset_seconds":3600,
        "timezone":"Europe/Paris","timezone_abbreviation":"GMT+1","elevation":170.0,
        "current_units":{"time":"iso8601","interval":"seconds","temperature_2m":"°C","weather_code":"wmo code","is_day":""},
        "current":{"time":"2026-12-09T23:15","interval":900,"temperature_2m":4.0,"weather_code":61,"is_day":0},
        "daily_units":{"time":"iso8601","weather_code":"wmo code","temperature_2m_max":"°C","temperature_2m_min":"°C"},
        "daily":{"time":["2026-12-09","2026-12-10","2026-12-11","2026-12-12","2026-12-13"],
        "weather_code":[61,61,80,2,61],"temperature_2m_max":[4.1,9.1,10.2,7.1,6.9],
        "temperature_2m_min":[0.7,4.1,7.1,1.7,1.4]}}
    """.trimIndent()

    private val places = """
        {"results":[
        {"id":2996944,"name":"Lyon","latitude":45.74906,"longitude":4.84789,"elevation":173.0,"country_code":"FR",
        "timezone":"Europe/Paris","population":520774,"country":"France","admin1":"Auvergne-Rhône-Alpes"},
        {"id":4434478,"name":"Lyon","latitude":34.21789,"longitude":-90.54204,"country_code":"US",
        "country":"États-Unis","admin1":"Mississippi","admin2":"Comté de Coahoma"},
        {"id":1,"name":"Luxembourg","latitude":49.6,"longitude":6.1,"country":"Luxembourg","admin1":"Luxembourg"},
        {"id":2,"name":"","latitude":1.0,"longitude":1.0},
        {"id":3,"name":"Nowhere"}
        ],"generationtime_ms":0.6}
    """.trimIndent()

    @Test
    fun `a forecast is read into whole degrees and skies`() {
        val report = OpenMeteo.parseReport(forecast, fahrenheit = false, fetchedAt = 1_000L)!!
        assertEquals(4, report.temperature)
        assertEquals(Sky.Rain, report.sky)
        assertFalse(report.isDay)
        assertEquals(5, report.days.size)
        assertEquals(DayForecast(LocalDate.of(2026, 12, 9), Sky.Rain, low = 1, high = 4), report.days[0])
        assertEquals(DayForecast(LocalDate.of(2026, 12, 11), Sky.Showers, low = 7, high = 10), report.days[2])
        assertEquals(Sky.PartlyCloudy, report.days[3].sky)
    }

    @Test
    fun `what is not a forecast is refused rather than half read`() {
        assertNull(OpenMeteo.parseReport("", false, 0L))
        assertNull(OpenMeteo.parseReport("<html>captive portal</html>", false, 0L))
        assertNull(OpenMeteo.parseReport("""{"error":true,"reason":"Latitude must be in range"}""", false, 0L))
        assertNull(OpenMeteo.parseReport(forecast.replace("2026-12-10", "tomorrow"), false, 0L))
        assertNull(OpenMeteo.parseReport(forecast.replace("\"temperature_2m\":4.0,", ""), false, 0L))
    }

    @Test
    fun `places found are listed with their region, unusable ones left out`() {
        val found = OpenMeteo.parsePlaces(places)
        assertEquals(
            listOf(
                WeatherPlace("Lyon", "Auvergne-Rhône-Alpes, France", 45.74906, 4.84789),
                WeatherPlace("Lyon", "Mississippi, États-Unis", 34.21789, -90.54204),
                // A town, its region and its country sharing one name say it once.
                WeatherPlace("Luxembourg", "", 49.6, 6.1),
            ),
            found,
        )
        assertTrue(
            "nothing found is an answer without results",
            OpenMeteo.parsePlaces("""{"generationtime_ms":0.05}""").isEmpty(),
        )
        assertTrue(OpenMeteo.parsePlaces("not json").isEmpty())
    }

    @Test
    fun `a place survives being stored`() {
        val place = WeatherPlace("Saint-Étienne", "Auvergne-Rhône-Alpes, France", 45.43389, 4.39)
        assertEquals(place, WeatherPlace.decode(place.encode()))
        assertNull(WeatherPlace.decode(null))
        assertNull(WeatherPlace.decode(""))
        assertNull(WeatherPlace.decode("Lyon\tFrance\tnorth\t4.8"))
    }

    @Test
    fun `weather codes become skies`() {
        assertEquals(Sky.Clear, OpenMeteo.sky(0))
        assertEquals(Sky.Clear, OpenMeteo.sky(1))
        assertEquals(Sky.Cloudy, OpenMeteo.sky(3))
        assertEquals(Sky.Fog, OpenMeteo.sky(48))
        assertEquals(Sky.Drizzle, OpenMeteo.sky(53))
        assertEquals(Sky.Rain, OpenMeteo.sky(66))
        assertEquals(Sky.Snow, OpenMeteo.sky(73))
        assertEquals(Sky.Snow, OpenMeteo.sky(86))
        assertEquals(Sky.Showers, OpenMeteo.sky(81))
        assertEquals(Sky.Storm, OpenMeteo.sky(96))
        assertEquals("a code not known yet is not a reason to show nothing", Sky.Cloudy, OpenMeteo.sky(42))
    }

    @Test
    fun `requests carry the name or the coordinates, and nothing else`() {
        assertEquals(
            "https://geocoding-api.open-meteo.com/v1/search?name=Saint-%C3%89tienne+du+Bois&count=6&language=fr&format=json",
            OpenMeteo.searchUrl("  Saint-Étienne du Bois ", "fr"),
        )
        val place = WeatherPlace("Lyon", "France", 45.74906, 4.84789)
        val url = OpenMeteo.forecastUrl(place, fahrenheit = false)
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?latitude=45.74906&longitude=4.84789&"))
        assertFalse("the name of the town is not sent with its coordinates", url.contains("Lyon"))
        assertFalse(url.contains("fahrenheit"))
        assertTrue(OpenMeteo.forecastUrl(place, fahrenheit = true).endsWith("&temperature_unit=fahrenheit"))
        assertTrue(OpenMeteo.usesFahrenheit(Locale.US))
        assertFalse(OpenMeteo.usesFahrenheit(Locale.FRANCE))
    }

    @Test
    fun `a report grows stale after half an hour`() {
        val report = OpenMeteo.parseReport(forecast, false, fetchedAt = 10_000_000L)!!
        assertFalse(report.isStale(10_000_000L + 29 * 60_000L))
        assertTrue(report.isStale(10_000_000L + 31 * 60_000L))
        assertTrue("a clock set back does not keep old weather for ever", report.isStale(9_000_000L))
    }
}
