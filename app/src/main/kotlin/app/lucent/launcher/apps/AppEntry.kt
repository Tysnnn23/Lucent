package app.lucent.launcher.apps

import android.content.ComponentName
import android.os.UserHandle

/**
 * One launchable activity, as shown on the home screen.
 *
 * @property installedAt when its app first arrived on the phone (milliseconds), 0 if unknown.
 * @property category the shelf its app declares for itself, if it declares one.
 */
data class AppEntry(
    val component: ComponentName,
    val user: UserHandle,
    val label: String,
    val installedAt: Long = 0L,
    val category: AppCategory? = null,
) {
    /** Unique across profiles: the same app can exist in a personal and a work profile. */
    val key: String = "${component.flattenToShortString()}@${user.hashCode()}"

    val packageName: String get() = component.packageName
}
