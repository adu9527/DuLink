package com.dulink.core.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.dulink.core.model.*
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.debugPreferences by preferencesDataStore("debug_preferences")
enum class ThemeMode(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }
data class InputPreferences(val encoding: InputEncoding = InputEncoding.HEX, val ending: LineEnding = LineEnding.NONE, val sppUuid: String = "00001101-0000-1000-8000-00805f9b34fb")
class DebugPreferences(context: Context) {
    private val store = context.debugPreferences
    private val encodingKey = stringPreferencesKey("encoding")
    private val endingKey = stringPreferencesKey("ending")
    private val uuidKey = stringPreferencesKey("spp_uuid")
    private val themeKey = stringPreferencesKey("theme")
    val theme = store.data.map { p -> ThemeMode.entries.firstOrNull { it.name == p[themeKey] } ?: ThemeMode.SYSTEM }
    suspend fun theme(value: ThemeMode) { store.edit { it[themeKey] = value.name } }
    val values = store.data.map { p -> InputPreferences(
        InputEncoding.entries.firstOrNull { it.name == p[encodingKey] } ?: InputEncoding.HEX,
        LineEnding.entries.firstOrNull { it.name == p[endingKey] } ?: LineEnding.NONE,
        p[uuidKey] ?: InputPreferences().sppUuid,
    ) }
    suspend fun input(encoding: InputEncoding, ending: LineEnding) { store.edit { it[encodingKey] = encoding.name; it[endingKey] = ending.name } }
    suspend fun uuid(value: String) { UUID.fromString(value); store.edit { it[uuidKey] = value } }
}
