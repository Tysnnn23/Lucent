package app.lucent.launcher.notifications

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What is kept of a notification: whose it is, and whether it counts. Never what it says. */
data class BadgeNote(val packageName: String, val user: Int, val ongoing: Boolean, val groupSummary: Boolean)

/**
 * How many notifications each app is waiting with. Pure counting, so that it can be tested
 * without a phone: what a notification says is never looked at.
 */
object Badges {
    /** The key counts are filed under: an app's package and the profile it runs in. */
    fun key(packageName: String, user: Int): String = "$packageName@$user"

    /**
     * Counts [notes] by app. A notification that cannot be dismissed (music playing, a download)
     * is not something waiting to be read, and the summary of a group repeats its members.
     */
    fun count(notes: List<BadgeNote>): Map<String, Int> =
        notes.filter { !it.ongoing && !it.groupSummary }.groupingBy { key(it.packageName, it.user) }.eachCount()

    /** What the mark on an icon says: the number, or "99+" beyond what fits. */
    fun label(count: Int): String = if (count > MAX_SHOWN) "$MAX_SHOWN+" else count.toString()

    private const val MAX_SHOWN = 99

    private val mutableCounts = MutableStateFlow(emptyMap<String, Int>())

    /** Counts as the system last reported them; empty while Lucent has no access. */
    val counts: StateFlow<Map<String, Int>> = mutableCounts.asStateFlow()

    internal fun publish(counts: Map<String, Int>) {
        mutableCounts.value = counts
    }

    /** Whether the user has let Lucent see which apps have notifications. */
    fun hasAccess(context: Context): Boolean {
        val listeners = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        val mine = ComponentName(context, BadgeService::class.java)
        return listeners.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    /** The system pages where that access is given, most specific first. */
    fun accessIntents(context: Context): List<Intent> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, BadgeService::class.java).flattenToString(),
                ),
            )
        }
        add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
}

/**
 * Tells Lucent which apps have notifications waiting, for the marks on their icons. The
 * system connects it only after the user has allowed it in the settings; nothing is read
 * from a notification but its app and whether it can be dismissed, and nothing is stored.
 */
class BadgeService : NotificationListenerService() {
    override fun onListenerConnected() = recount()

    override fun onListenerDisconnected() = Badges.publish(emptyMap())

    override fun onNotificationPosted(notification: StatusBarNotification?) = recount()

    override fun onNotificationRemoved(notification: StatusBarNotification?) = recount()

    private fun recount() {
        // The system may refuse the list while it is (dis)connecting the listener.
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        Badges.publish(
            Badges.count(
                active.map { posted ->
                    BadgeNote(
                        packageName = posted.packageName,
                        user = posted.user.hashCode(),
                        ongoing = posted.isOngoing || !posted.isClearable,
                        groupSummary = posted.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
                    )
                },
            ),
        )
    }
}
