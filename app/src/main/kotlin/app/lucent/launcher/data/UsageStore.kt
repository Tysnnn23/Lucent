package app.lucent.launcher.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.usageDataStore: DataStore<Preferences> by preferencesDataStore(name = "usage")

/**
 * How many times each app was opened from Lucent, used only to order search suggestions.
 * Kept in app storage; it never leaves the device and needs no permission.
 */
class UsageStore(context: Context) {
    private val store = context.applicationContext.usageDataStore

    /** App key to launch count. */
    val launchCounts: Flow<Map<String, Int>> = store.data.map { prefs ->
        prefs.asMap().mapNotNull { (key, value) -> (value as? Int)?.let { key.name to it } }.toMap()
    }

    suspend fun recordLaunch(appKey: String) {
        val key = intPreferencesKey(appKey)
        withContext(Dispatchers.IO) { store.edit { prefs -> prefs[key] = (prefs[key] ?: 0) + 1 } }
    }
}
