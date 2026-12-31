package com.oli88.officereader.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.oli88.officereader.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "office_reader_prefs"
)

/**
 * Lightweight Preferences DataStore repository for PDF Night Mode, pinned documents,
 * and an LRU-bounded reading position map (capped at the 50 most recent documents).
 */
class UserPreferencesRepository(context: Context) {

    private val dataStore = context.applicationContext.userPreferencesDataStore

    private val safeData: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val isPdfNightModeEnabled: Flow<Boolean> = safeData.map { prefs ->
        prefs[KEY_PDF_NIGHT_MODE] ?: false
    }

    val themeMode: Flow<ThemeMode> = safeData.map { prefs ->
        val raw = prefs[KEY_THEME_MODE]
        raw?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.SYSTEM
    }

    val isDynamicColorEnabled: Flow<Boolean> = safeData.map { prefs ->
        prefs[KEY_DYNAMIC_COLOR] ?: true
    }

    val pinnedDocumentUris: Flow<Set<String>> = safeData.map { prefs ->
        prefs[KEY_PINNED_URIS] ?: emptySet()
    }

    suspend fun setPdfNightModeEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_PDF_NIGHT_MODE] = enabled
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setDynamicColorEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_DYNAMIC_COLOR] = enabled
        }
    }

    suspend fun togglePinnedDocument(uriString: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_PINNED_URIS] ?: emptySet()
            prefs[KEY_PINNED_URIS] = if (uriString in current) {
                current - uriString
            } else {
                current + uriString
            }
        }
    }

    suspend fun getReadingPosition(documentKey: String): Int {
        val raw = safeData.first()[KEY_READING_POSITIONS] ?: return 0
        val positions = decodeLruPositions(raw)
        return positions[documentKey] ?: 0
    }

    suspend fun saveReadingPosition(documentKey: String, itemIndex: Int) {
        val clampedIndex = itemIndex.coerceAtLeast(0)
        dataStore.edit { prefs ->
            val raw = prefs[KEY_READING_POSITIONS]
            val positions = decodeLruPositions(raw)

            // Re-insert at the tail to mark as most recently used.
            positions.remove(documentKey)
            if (clampedIndex > 0) {
                positions[documentKey] = clampedIndex
            }

            // Evict oldest entries if above LRU cap.
            while (positions.size > MAX_STORED_POSITIONS) {
                val oldestKey = positions.keys.firstOrNull() ?: break
                positions.remove(oldestKey)
            }

            prefs[KEY_READING_POSITIONS] = encodeLruPositions(positions)
        }
    }

    private fun decodeLruPositions(rawJson: String?): LinkedHashMap<String, Int> {
        val result = LinkedHashMap<String, Int>()
        if (rawJson.isNullOrBlank()) return result
        try {
            val array = JSONArray(rawJson)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val key = obj.optString(JSON_KEY_URI, "")
                val index = obj.optInt(JSON_KEY_INDEX, 0)
                if (key.isNotEmpty() && index >= 0) {
                    result[key] = index
                }
            }
        } catch (_: Exception) {
            // Ignore malformed legacy entries and start fresh.
        }
        return result
    }

    private fun encodeLruPositions(positions: LinkedHashMap<String, Int>): String {
        val array = JSONArray()
        for ((uri, index) in positions) {
            val obj = JSONObject()
            obj.put(JSON_KEY_URI, uri)
            obj.put(JSON_KEY_INDEX, index)
            array.put(obj)
        }
        return array.toString()
    }

    companion object {
        private const val MAX_STORED_POSITIONS = 50
        private const val JSON_KEY_URI = "u"
        private const val JSON_KEY_INDEX = "i"

        private val KEY_PDF_NIGHT_MODE = booleanPreferencesKey("pdf_night_mode")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color_enabled")
        private val KEY_PINNED_URIS = stringSetPreferencesKey("pinned_document_uris")
        private val KEY_READING_POSITIONS = stringPreferencesKey("reading_positions_lru")
    }
}
