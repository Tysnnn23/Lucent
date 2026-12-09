package app.lucent.launcher.weather

import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A town the weather is asked for: what the user picked from a search by name. */
data class WeatherPlace(val name: String, val region: String, val latitude: Double, val longitude: Double) {
    /** One line for storage; names never hold a tab. */
    fun encode(): String = listOf(name, region, latitude.toString(), longitude.toString()).joinToString("\t")

    companion object {
        fun decode(text: String?): WeatherPlace? {
            val fields = text?.split('\t') ?: return null
            if (fields.size != 4 || fields[0].isEmpty()) return null
            val latitude = fields[2].toDoubleOrNull() ?: return null
            val longitude = fields[3].toDoubleOrNull() ?: return null
            return WeatherPlace(fields[0], fields[1], latitude, longitude)
        }
    }
}

/** What the sky is doing, as far as a small drawing can tell. */
enum class Sky { Clear, PartlyCloudy, Cloudy, Fog, Drizzle, Rain, Showers, Snow, Storm }

data class DayForecast(val date: LocalDate, val sky: Sky, val low: Int, val high: Int)

/**
 * The weather at a place, in whole degrees of [fahrenheit] or Celsius.
 *
 * @param fetchedAt when it was asked for, in milliseconds since the epoch.
 */
data class WeatherReport(
    val temperature: Int,
    val sky: Sky,
    val isDay: Boolean,
    val days: List<DayForecast>,
    val fahrenheit: Boolean,
    val fetchedAt: Long,
) {
    /** Too old to show without asking again. */
    fun isStale(now: Long): Boolean = now - fetchedAt > STALE_AFTER_MILLIS || now < fetchedAt

    companion object {
        const val STALE_AFTER_MILLIS = 30 * 60 * 1000L
    }
}

/**
 * The two questions asked of Open-Meteo, and how its answers are read. No key, no account: a
 * request carries the name typed, or the coordinates of the place chosen, and nothing else.
 */
object OpenMeteo {
    const val FORECAST_DAYS = 5

    /** Countries that count degrees in Fahrenheit. */
    private val FAHRENHEIT_COUNTRIES = setOf("US", "BS", "BZ", "KY", "LR", "PW", "FM", "MH")

    fun usesFahrenheit(locale: Locale): Boolean = locale.country in FAHRENHEIT_COUNTRIES

    fun searchUrl(query: String, language: String): String =
        "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(query.trim(), "UTF-8")}" +
            "&count=6&language=${URLEncoder.encode(language, "UTF-8")}&format=json"

    fun forecastUrl(place: WeatherPlace, fahrenheit: Boolean): String =
        "https://api.open-meteo.com/v1/forecast?latitude=${place.latitude}&longitude=${place.longitude}" +
            "&current=temperature_2m,weather_code,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&timezone=auto&forecast_days=$FORECAST_DAYS" +
            if (fahrenheit) "&temperature_unit=fahrenheit" else ""

    /** The places a search found; none when it found nothing or the answer cannot be read. */
    fun parsePlaces(json: String): List<WeatherPlace> = try {
        val results = JSONObject(json).optJSONArray("results") ?: JSONArray()
        (0 until results.length()).mapNotNull { index ->
            val result = results.getJSONObject(index)
            val name = result.optString("name")
            if (name.isEmpty() || !result.has("latitude") || !result.has("longitude")) return@mapNotNull null
            val region = listOf(result.optString("admin1"), result.optString("country"))
                .filter { it.isNotEmpty() && it != name }
                .joinToString(", ")
            // Tabs separate the fields of a stored place.
            WeatherPlace(
                name.replace('\t', ' '),
                region.replace('\t', ' '),
                result.getDouble("latitude"),
                result.getDouble("longitude"),
            )
        }
    } catch (_: JSONException) {
        emptyList()
    }

    /** The weather in a forecast answer; null when it cannot be read. */
    fun parseReport(json: String, fahrenheit: Boolean, fetchedAt: Long): WeatherReport? = try {
        val root = JSONObject(json)
        val current = root.getJSONObject("current")
        val daily = root.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val codes = daily.getJSONArray("weather_code")
        val highs = daily.getJSONArray("temperature_2m_max")
        val lows = daily.getJSONArray("temperature_2m_min")
        val days = (0 until dates.length()).map { index ->
            DayForecast(
                date = LocalDate.parse(dates.getString(index)),
                sky = sky(codes.getInt(index)),
                low = lows.getDouble(index).roundToInt(),
                high = highs.getDouble(index).roundToInt(),
            )
        }
        WeatherReport(
            temperature = current.getDouble("temperature_2m").roundToInt(),
            sky = sky(current.getInt("weather_code")),
            isDay = current.optInt("is_day", 1) != 0,
            days = days,
            fahrenheit = fahrenheit,
            fetchedAt = fetchedAt,
        )
    } catch (_: JSONException) {
        null
    } catch (_: java.time.format.DateTimeParseException) {
        null
    }

    /** A WMO weather code as a [Sky]. */
    fun sky(code: Int): Sky = when (code) {
        0, 1 -> Sky.Clear
        2 -> Sky.PartlyCloudy
        3 -> Sky.Cloudy
        45, 48 -> Sky.Fog
        in 51..57 -> Sky.Drizzle
        in 61..67 -> Sky.Rain
        in 71..77, 85, 86 -> Sky.Snow
        in 80..82 -> Sky.Showers
        in 95..99 -> Sky.Storm
        else -> Sky.Cloudy
    }
}
