package app.lucent.launcher.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.lucent.launcher.home.LayoutCodec
import app.lucent.launcher.home.StoredLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val Context.layoutDataStore: DataStore<Preferences> by preferencesDataStore(name = "layout")

/** Keeps the arrangement of the home screen across restarts. Local storage only. */
class LayoutStore(context: Context) {
    private val store = context.applicationContext.layoutDataStore

    /** Null on a first run, or when what is stored cannot be read. */
    suspend fun load(): StoredLayout? = store.data.first()[HOME]?.let(LayoutCodec::decode)

    suspend fun save(layout: StoredLayout) {
        // Off the caller's thread on purpose: DataStore runs the edit in the caller's context,
        // and a write must never wait for the main thread to be free.
        withContext(Dispatchers.IO) { store.edit { it[HOME] = LayoutCodec.encode(layout) } }
    }

    private companion object {
        val HOME = stringPreferencesKey("home")
    }
}
