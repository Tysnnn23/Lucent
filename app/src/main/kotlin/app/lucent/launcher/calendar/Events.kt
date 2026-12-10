package app.lucent.launcher.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Something in the user's calendar.
 *
 * @param start when it begins, in milliseconds since the epoch; for one that lasts all day,
 *   midnight UTC of its first day, as the system's calendar stores it.
 * @param end when it is over, on the same terms.
 * @param color the colour of its calendar, or 0 when the calendar has none.
 */
data class CalendarEvent(
    val title: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean = false,
    val color: Int = 0,
)

/** What the calendar widget knows of the user's calendar. */
data class AgendaState(
    /** False until the user lets Lucent read the calendar; nothing is read before. */
    val allowed: Boolean = false,
    val events: List<CalendarEvent> = emptyList(),
)

/** Which day an entry of the agenda falls on, as the widget words it. */
enum class AgendaDay { Today, Tomorrow, Later }

/** The reading of events that needs no phone: what is still to come, and how to word it. */
object Agenda {
    /** How far ahead the widget looks. */
    const val DAYS_AHEAD = 7L

    /** The first day [event] falls on, where the user is. */
    fun firstDay(event: CalendarEvent, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(event.start).atZone(if (event.allDay) ZoneOffset.UTC else zone).toLocalDate()

    /** The moment [event] is over, where the user is. */
    private fun over(event: CalendarEvent, zone: ZoneId): Instant = if (event.allDay) {
        // Stored as UTC midnights; it lasts until midnight of the user's own day.
        Instant.ofEpochMilli(event.end).atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone).toInstant()
    } else {
        Instant.ofEpochMilli(event.end)
    }

    /** The moment [event] begins, where the user is. */
    private fun begins(event: CalendarEvent, zone: ZoneId): Instant =
        if (event.allDay) firstDay(event, zone).atStartOfDay(zone).toInstant() else Instant.ofEpochMilli(event.start)

    /**
     * What is not over yet at [now], soonest first, at most [limit]: what lasts all day before
     * what has an hour on the same day.
     */
    fun upcoming(events: List<CalendarEvent>, now: Instant, zone: ZoneId, limit: Int): List<CalendarEvent> = events
        .filter { over(it, zone).isAfter(now) }
        .sortedWith(compareBy({ begins(it, zone) }, { !it.allDay }, { it.title }))
        .take(limit)

    /** Whether [event] is for today, tomorrow or later, seen from [today]. One under way is today's. */
    fun day(event: CalendarEvent, today: LocalDate, zone: ZoneId): AgendaDay {
        val first = firstDay(event, zone)
        return when {
            !first.isAfter(today) -> AgendaDay.Today
            first == today.plusDays(1) -> AgendaDay.Tomorrow
            else -> AgendaDay.Later
        }
    }

    /** The hour [event] starts at, where the user is; null when it lasts all day. */
    fun startTime(event: CalendarEvent, zone: ZoneId): LocalTime? = if (event.allDay) {
        null
    } else {
        Instant.ofEpochMilli(
            event.start,
        ).atZone(zone).toLocalTime().withSecond(0).withNano(0)
    }
}
