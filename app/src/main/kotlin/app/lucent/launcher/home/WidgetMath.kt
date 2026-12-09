package app.lucent.launcher.home

import java.time.DayOfWeek
import java.time.LocalDate

/** What the house widgets show, worked out away from the screen so that it can be tested. */
object WidgetMath {
    /** Angles of the hands of a clock, in degrees clockwise from twelve. */
    class Hands(val hour: Float, val minute: Float, val second: Float)

    fun hands(hour: Int, minute: Int, second: Int): Hands = Hands(
        hour = (hour % 12 + minute / 60f) * 30f,
        minute = (minute + second / 60f) * 6f,
        second = second * 6f,
    )

    /**
     * The days of [date]'s month laid out in weeks starting on [firstDay]: day numbers, with
     * null where a week reaches into another month.
     */
    fun monthGrid(date: LocalDate, firstDay: DayOfWeek): List<List<Int?>> {
        val first = date.withDayOfMonth(1)
        val lead = (first.dayOfWeek.value - firstDay.value + 7) % 7
        val cells = List<Int?>(lead) { null } + (1..date.lengthOfMonth()).toList()
        return cells.chunked(7).map { week -> week + List<Int?>(7 - week.size) { null } }
    }

    /** The seven days of a week in the order [firstDay] puts them. */
    fun weekDays(firstDay: DayOfWeek): List<DayOfWeek> = (0L until 7L).map { firstDay.plus(it) }

    /** Battery level in percent from what the system reports, or null when it does not say. */
    fun batteryPercent(level: Int, scale: Int): Int? =
        if (level < 0 || scale <= 0) null else (level * 100f / scale).toInt().coerceIn(0, 100)
}
