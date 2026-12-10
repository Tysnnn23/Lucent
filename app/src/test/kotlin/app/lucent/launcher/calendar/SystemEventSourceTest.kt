package app.lucent.launcher.calendar

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/** Stands in for the phone's calendar: answers with its rows, and remembers what was asked. */
private class FakeCalendar : ContentProvider() {
    val asked = ArrayList<Uri>()
    var rows = emptyList<Array<Any?>>()

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        columns: Array<String>?,
        where: String?,
        args: Array<String>?,
        order: String?,
    ): Cursor {
        asked += uri
        return MatrixCursor(columns).apply { rows.forEach(::addRow) }
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemEventSourceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val calendar = FakeCalendar().also {
        ShadowContentResolver.registerProviderInternal(CalendarContract.AUTHORITY, it)
    }

    @Test
    fun `nothing is read until the user allows it`() = runBlocking {
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
        val source = SystemEventSource(app)
        assertFalse(source.allowed())
        assertTrue(source.between(1_000L, 2_000L).isEmpty())
        assertTrue("the calendar was not even asked", calendar.asked.isEmpty())
    }

    @Test
    fun `events of the span asked for are read, save those the user declined`() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        calendar.rows = listOf(
            arrayOf(
                "Dentist",
                5_000L,
                6_000L,
                0,
                0xFF3366FF.toInt(),
                CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED,
            ),
            arrayOf("Party", 6_000L, 7_000L, 0, 0, CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED),
            arrayOf(null, 8_000L, 9_000L, 1, 0, CalendarContract.Attendees.ATTENDEE_STATUS_NONE),
        )
        val source = SystemEventSource(app)
        assertTrue(source.allowed())
        assertEquals(
            listOf(
                CalendarEvent("Dentist", 5_000L, 6_000L, allDay = false, color = 0xFF3366FF.toInt()),
                CalendarEvent("", 8_000L, 9_000L, allDay = true, color = 0),
            ),
            source.between(1_000L, 20_000L),
        )
        assertEquals(listOf("1000", "20000"), calendar.asked.single().pathSegments.takeLast(2))
    }
}
