package app.lucent.launcher.apps

import android.content.ComponentName
import android.os.UserHandle

/** One launchable activity, as shown on the home screen. */
data class AppEntry(val component: ComponentName, val user: UserHandle, val label: String) {
    /** Unique across profiles: the same app can exist in a personal and a work profile. */
    val key: String = "${component.flattenToShortString()}@${user.hashCode()}"

    val packageName: String get() = component.packageName
}
