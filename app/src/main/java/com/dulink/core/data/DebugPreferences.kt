package com.dulink.core.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.dulink.core.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.debugPreferences by preferencesDataStore("debug_preferences")

/** 标准串口服务 UUID（SPP / UUID 1101）。 */
const val StandardSppUuid = "00001101-0000-1000-8000-00805f9b34fb"

enum class ThemeMode(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }
data class InputPreferences(val encoding: InputEncoding = InputEncoding.HEX, val ending: LineEnding = LineEnding.NONE, val sppUuid: String = StandardSppUuid)

/** 命名保存的 SPP UUID 配置，连接弹框里可一键点入。 */
@Serializable
data class SppUuidProfile(val name: String, val uuid: String)

private val uuidProfileJson = Json { ignoreUnknownKeys = true }

private fun decodeUuidProfiles(raw: String?): List<SppUuidProfile> =
    raw?.let { text -> runCatching { uuidProfileJson.decodeFromString<List<SppUuidProfile>>(text) }.getOrNull() }.orEmpty()

class DebugPreferences(context: Context) {
    private val store = context.debugPreferences
    private val encodingKey = stringPreferencesKey("encoding")
    private val endingKey = stringPreferencesKey("ending")
    private val uuidKey = stringPreferencesKey("spp_uuid")
    private val uuidProfilesKey = stringPreferencesKey("spp_uuid_profiles")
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
    val uuidProfiles = store.data.map { p -> decodeUuidProfiles(p[uuidProfilesKey]) }
    suspend fun saveUuidProfiles(profiles: List<SppUuidProfile>) {
        profiles.forEach { UUID.fromString(it.uuid) }
        store.edit { it[uuidProfilesKey] = uuidProfileJson.encodeToString(profiles) }
    }

    /** 新增或按 UUID 去重更新一条配置；名称留空时自动编号。 */
    suspend fun addUuidProfile(name: String, value: String) {
        val text = value.trim()
        UUID.fromString(text)
        val current = uuidProfiles.first().filterNot { it.uuid.equals(text, ignoreCase = true) }
        val label = name.trim().ifEmpty { "配置 ${current.size + 1}" }
        saveUuidProfiles(current + SppUuidProfile(label, text))
    }

    suspend fun removeUuidProfile(value: String) {
        saveUuidProfiles(uuidProfiles.first().filterNot { it.uuid.equals(value.trim(), ignoreCase = true) })
    }
}
