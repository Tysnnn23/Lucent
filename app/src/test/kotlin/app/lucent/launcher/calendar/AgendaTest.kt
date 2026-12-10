package app.lucent.launcher.calendar

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgendaTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 10)

    private fun at(day: LocalDate, hour: Int, minute: Int = 0, zone: ZoneId = paris) =
        LocalDateTime.of(day, LocalTime.of(hour, minute)).atZone(zone).toInstant()

    private fun timed(title: String, day: LocalDate, from: Int, to: Int) =
        CalendarEvent(title, at(day, from).toEpochMilli(), at(day, to).toEpochMilli())

    /** As the system stores it: from midnight UTC of its day to midnight UTC of the next. */
    private fun allDay(title: String, day: LocalDate, days: Long = 1) = CalendarEvent(
        title,
        day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        day.plusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        allDay = true,
    )

    @Test
    fun `what is over is left out, what is under way stays, soonest first`() {
        val events = listOf(
            timed("dinner", today, 20, 22),
            timed("breakfast", today, 8, 9),
            timed("meeting", today, 10, 12),
            timed("dentist", today.plusDays(1), 9, 10),
            allDay("holiday", today),
        )
        val now = at(today, 11)
        assertEquals(
            listOf("holiday", "meeting", "dinner", "dentist"),
            Agenda.upcoming(events, now, paris, 5).map { it.title },
        )
        assertEquals(listOf("holiday", "meeting"), Agenda.upcoming(events, now, paris, 2).map { it.title })
        // Late in the evening the day-long one is still today's; after midnight it is over.
        assertEquals(
            listOf("holiday", "dentist"),
            Agenda.upcoming(events, at(today, 23, 30), paris, 5).map {
                it.title
            },
        )
        assertEquals(
            listOf("dentist"),
            Agenda.upcoming(events, at(today.plusDays(1), 0, 30), paris, 5).map {
                it.title
            },
        )
    }

    @Test
    fun `a day-long event belongs to the user's own day, wherever they are`() {
        val birthday = allDay("birthday", today)
        // In Tokyo, midnight UTC is nine in the morning; the birthday is still the 10th's.
        val tokyo = ZoneId.of("Asia/Tokyo")
        val honolulu = ZoneId.of("Pacific/Honolulu")
        for (zone in listOf(paris, tokyo, honolulu)) {
            assertEquals(today, Agenda.firstDay(birthday, zone))
            assertEquals(AgendaDay.Today, Agenda.day(birthday, today, zone))
            assertEquals(listOf(birthday), Agenda.upcoming(listOf(birthday), at(today, 23, 59, zone), zone, 3))
            assertEquals(
                emptyList<CalendarEvent>(),
                Agenda.upcoming(listOf(birthday), at(today.plusDays(1), 0, 1, zone), zone, 3),
            )
        }
        assertNull(Agenda.startTime(birthday, paris))
    }

    @Test
    fun `an event is for today, tomorrow or later, and one already begun is today's`() {
        assertEquals(AgendaDay.Today, Agenda.day(timed("a", today, 18, 19), today, paris))
        assertEquals(AgendaDay.Tomorrow, Agenda.day(timed("b", today.plusDays(1), 0, 1), today, paris))
        assertEquals(AgendaDay.Later, Agenda.day(timed("c", today.plusDays(2), 9, 10), today, paris))
        assertEquals(AgendaDay.Today, Agenda.day(allDay("trip", today.minusDays(2), days = 5), today, paris))
        assertEquals(LocalTime.of(18, 0), Agenda.startTime(timed("a", today, 18, 19), paris))
        // The same moment is another hour elsewhere.
        assertEquals(LocalTime.of(17, 0), Agenda.startTime(timed("a", today, 18, 19), ZoneId.of("Europe/London")))
    }
}
