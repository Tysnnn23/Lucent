package app.lucent.launcher.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the calendar widget gets the user's events from. */
interface EventSource {
    /** Whether the user lets Lucent read the calendar. */
    fun allowed(): Boolean

    /** What the calendar holds between [from] and [to]; empty without the user's leave. */
    suspend fun between(from: Long, to: Long): List<CalendarEvent>
}

/**
 * The phone's own calendar, read through the system and only read: titles, hours and the
 * calendar's colour, of the calendars the user shows in their calendar app. Nothing of it is
 * kept, and nothing leaves the phone.
 */
class SystemEventSource(context: Context) : EventSource {
    private val context = context.applicationContext

    override fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    override suspend fun between(from: Long, to: Long): List<CalendarEvent> = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .let { ContentUris.appendId(it, from) }
            .let { ContentUris.appendId(it, to) }
            .build()
        runCatching {
            context.contentResolver.query(
                uri,
                COLUMNS,
                "${CalendarContract.Instances.VISIBLE} = 1",
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                val events = ArrayList<CalendarEvent>()
                while (cursor.moveToNext() && events.size < MAX_EVENTS) {
                    // An invitation the user turned down is not something they are going to.
                    if (cursor.getInt(5) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    events += CalendarEvent(
                        title = cursor.getString(0).orEmpty(),
                        start = cursor.getLong(1),
                        end = cursor.getLong(2),
                        allDay = cursor.getInt(3) != 0,
                        color = cursor.getInt(4),
                    )
                }
                events
            }
        }.getOrNull().orEmpty()
    }

    private companion object {
        const val MAX_EVENTS = 40
        val COLUMNS = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
        )
    }
}
