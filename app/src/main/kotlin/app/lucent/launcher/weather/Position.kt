package app.lucent.launcher.weather

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import app.lucent.launcher.R
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where the weather follows the user: whether they chose that, and how the last look went. */
enum class PositionStatus {
    /** The weather is for a town picked by name. */
    Off,

    /** Being looked for right now. */
    Locating,

    /** The weather is for where the user is. */
    Following,

    /** Asked for, but the phone could not say where it is. */
    Failed,
}

/** The arithmetic of positions, which needs no phone. */
object Position {
    /** A place has to be this far from the last one for the weather to move with the user. */
    const val MOVED_KILOMETRES = 5.0

    /**
     * Coordinates as they are sent: to two decimals, about a kilometre. The weather is the
     * same a street further, and nobody needs to know which street.
     */
    fun coarse(degrees: Double): Double = (degrees * 100.0).roundToLong() / 100.0

    /** Kilometres between two points of the globe, as the crow flies. */
    fun kilometres(fromLatitude: Double, fromLongitude: Double, toLatitude: Double, toLongitude: Double): Double {
        val latitude = Math.toRadians(toLatitude - fromLatitude)
        val longitude = Math.toRadians(toLongitude - fromLongitude)
        val a = sin(latitude / 2).pow(2) +
            cos(Math.toRadians(fromLatitude)) * cos(Math.toRadians(toLatitude)) * sin(longitude / 2).pow(2)
        return 2 * EARTH_KILOMETRES * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Whether [to] is far enough from [from] for its weather to be another weather. */
    fun moved(from: WeatherPlace?, to: WeatherPlace): Boolean = from == null ||
        kilometres(from.latitude, from.longitude, to.latitude, to.longitude) > MOVED_KILOMETRES

    private const val EARTH_KILOMETRES = 6371.0
}

/** Where the phone is, for the weather. An interface so that tests need no phone. */
interface PositionSource {
    /** Whether the user lets Lucent know roughly where the phone is. */
    fun allowed(): Boolean

    /** Where the phone is, coarsely, with the name of the place; null when it cannot be told. */
    suspend fun locate(): WeatherPlace?
}

/**
 * The phone's own sense of where it is, at the coarse precision the system gives for the
 * approximate-location permission, read once when asked and never in the background.
 */
class SystemPositionSource(context: Context) : PositionSource {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(LocationManager::class.java)

    override fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override suspend fun locate(): WeatherPlace? {
        if (!allowed() || manager == null) return null
        val location = fresh() ?: lastKnown() ?: return null
        val latitude = Position.coarse(location.latitude)
        val longitude = Position.coarse(location.longitude)
        val (name, region) = named(latitude, longitude)
        return WeatherPlace(
            name.ifEmpty {
                context.getString(R.string.weather_my_position)
            },
            region,
            latitude,
            longitude,
        )
    }

    /** A position asked for now, from whichever provider answers within a few seconds. */
    @Suppress("MissingPermission")
    private suspend fun fresh(): Location? {
        val manager = manager ?: return null
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            ?: return null
        return withTimeoutOrNull(LOCATE_TIMEOUT_MILLIS) {
            suspendCancellableCoroutine<Location?> { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                runCatching {
                    manager.getCurrentLocation(provider, signal, context.mainExecutor) { found ->
                        if (continuation.isActive) continuation.resume(found)
                    }
                }.onFailure { if (continuation.isActive) continuation.resume(null) }
            }
        }
    }

    /** The last position any app was given: good enough for the weather when nothing fresher comes. */
    @Suppress("MissingPermission")
    private fun lastKnown(): Location? {
        val manager = manager ?: return null
        return runCatching { manager.getProviders(true) }.getOrDefault(emptyList())
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** The town and region at a point, when the phone has a service that knows; empty otherwise. */
    private suspend fun named(latitude: Double, longitude: Double): Pair<String, String> {
        if (!Geocoder.isPresent()) return "" to ""
        val found = withTimeoutOrNull(NAME_TIMEOUT_MILLIS) {
            withContext(Dispatchers.IO) {
                suspendCancellableCoroutine<Address?> { continuation ->
                    runCatching {
                        Geocoder(context, Locale.getDefault()).getFromLocation(latitude, longitude, 1) { addresses ->
                            if (continuation.isActive) continuation.resume(addresses.firstOrNull())
                        }
                    }.onFailure { if (continuation.isActive) continuation.resume(null) }
                }
            }
        } ?: return "" to ""
        val town = found.locality ?: found.subAdminArea ?: found.adminArea ?: ""
        val region = listOfNotNull(found.adminArea.takeIf { it != town }, found.countryName).joinToString(", ")
        return town to region
    }

    private companion object {
        const val LOCATE_TIMEOUT_MILLIS = 8_000L
        const val NAME_TIMEOUT_MILLIS = 5_000L
    }
}
