package app.lucent.launcher.notifications

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BadgesTest {
    private fun note(app: String, user: Int = 0, ongoing: Boolean = false, summary: Boolean = false) =
        BadgeNote(app, user, ongoing, summary)

    @Test
    fun `notifications are counted by app and profile`() {
        val counts = Badges.count(
            listOf(note("mail"), note("mail"), note("chat"), note("mail", user = 10)),
        )
        assertEquals(mapOf("mail@0" to 2, "chat@0" to 1, "mail@10" to 1), counts)
        assertTrue(Badges.count(emptyList()).isEmpty())
    }

    @Test
    fun `what is not waiting to be read does not count`() {
        val counts = Badges.count(
            listOf(
                note("music", ongoing = true),
                // A group of three messages is four notifications: the three, and their summary.
                note("chat", summary = true),
                note("chat"),
                note("chat"),
                note("chat"),
            ),
        )
        assertEquals(mapOf("chat@0" to 3), counts)
    }

    @Test
    fun `a count that does not fit says so`() {
        assertEquals("1", Badges.label(1))
        assertEquals("99", Badges.label(99))
        assertEquals("99+", Badges.label(100))
    }

    @Test
    fun `access is the user's to give, on the system's own page`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertFalse(Badges.hasAccess(context))
        val pages = Badges.accessIntents(context)
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, pages.first().action)
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, pages.last().action)

        val mine = "${context.packageName}/${BadgeService::class.java.name}"
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "other/.Listener:$mine")
        assertTrue(Badges.hasAccess(context))
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
    }
}
