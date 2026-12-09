package app.lucent.launcher.weather

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the weather comes from. An interface so that tests need no network. */
interface WeatherSource {
    /** Places called [query], best match first; null when the search could not be made. */
    suspend fun search(query: String, language: String): List<WeatherPlace>?

    /** The weather at [place] now; null when it could not be fetched. */
    suspend fun fetch(place: WeatherPlace, fahrenheit: Boolean): WeatherReport?

    /** The last report fetched for [place], however old, so that the widget is not blank offline. */
    suspend fun remembered(place: WeatherPlace, fahrenheit: Boolean): WeatherReport?
}

/**
 * Open-Meteo over HTTPS. The only thing Lucent ever sends anywhere: a town's name while it is
 * searched for, then the coordinates of the town chosen. The last answer is kept in a file.
 */
class OpenMeteoSource(context: Context) : WeatherSource {
    private val cache = File(context.applicationContext.filesDir, "weather.txt")

    override suspend fun search(query: String, language: String): List<WeatherPlace>? = withContext(Dispatchers.IO) {
        get(OpenMeteo.searchUrl(query, language))?.let(OpenMeteo::parsePlaces)
    }

    override suspend fun fetch(place: WeatherPlace, fahrenheit: Boolean): WeatherReport? = withContext(Dispatchers.IO) {
        val json = get(OpenMeteo.forecastUrl(place, fahrenheit)) ?: return@withContext null
        val now = System.currentTimeMillis()
        val report = OpenMeteo.parseReport(json, fahrenheit, now) ?: return@withContext null
        try {
            cache.writeText("${stamp(place, fahrenheit)}\n$now\n$json")
        } catch (_: IOException) {
            // Not remembered, then; the report itself is good.
        }
        report
    }

    override suspend fun remembered(place: WeatherPlace, fahrenheit: Boolean): WeatherReport? =
        withContext(Dispatchers.IO) {
            try {
                val parts = cache.readText().split('\n', limit = 3)
                if (parts.size != 3 || parts[0] != stamp(place, fahrenheit)) return@withContext null
                OpenMeteo.parseReport(parts[2], fahrenheit, parts[1].toLongOrNull() ?: return@withContext null)
            } catch (_: IOException) {
                null
            }
        }

    private fun stamp(place: WeatherPlace, fahrenheit: Boolean) = "${place.latitude},${place.longitude},$fahrenheit"

    private fun get(address: String): String? {
        val connection = try {
            URL(address).openConnection() as HttpURLConnection
        } catch (_: IOException) {
            return null
        }
        return try {
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            connection.inputStream.bufferedReader().use { reader ->
                // An answer is a few kilobytes; anything much larger is not one.
                val buffer = CharArray(MAX_ANSWER_CHARS)
                val text = StringBuilder()
                while (text.length < MAX_ANSWER_CHARS) {
                    val read = reader.read(buffer, 0, MAX_ANSWER_CHARS - text.length)
                    if (read < 0) break
                    text.append(buffer, 0, read)
                }
                text.toString()
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000
        const val MAX_ANSWER_CHARS = 256 * 1024
    }
}
