package app.lucent.launcher.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * What keeps a home screen alive on phones that are eager to stop apps, MagicOS first among
 * them. Nothing here changes a setting: each intent opens the page where the user does, and
 * none needs a permission.
 */
object DeviceCare {
    /** True on Honor and Huawei phones, whose system manager decides which apps may keep running. */
    fun isMagicOs(manufacturer: String = Build.MANUFACTURER): Boolean =
        manufacturer.equals("honor", ignoreCase = true) || manufacturer.equals("huawei", ignoreCase = true)

    /** True once the system no longer puts Lucent to sleep to save battery. */
    fun isBatteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** Where battery optimisation is turned off for an app, most specific first. */
    fun batteryIntents(context: Context): List<Intent> = listOf(
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        appDetails(context),
    )

    /**
     * Where MagicOS lets an app be "managed manually" (allowed to start by itself and to run in
     * the background), most specific first. The names of these pages are the vendor's and have
     * moved between versions, so the app's own settings page closes the list.
     */
    fun startupIntents(context: Context): List<Intent> = listOf(
        component("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        component(
            "com.hihonor.systemmanager",
            "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity",
        ),
        component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        component("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
        appDetails(context),
    )

    /** Starts the first of [intents] that the phone has; answers whether one opened. */
    fun open(context: Context, intents: List<Intent>): Boolean = intents.any { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    }

    private fun component(packageName: String, className: String) =
        Intent().setComponent(ComponentName(packageName, className))

    /** Lucent's own page in the system's settings, where its permissions are changed. */
    fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
}
