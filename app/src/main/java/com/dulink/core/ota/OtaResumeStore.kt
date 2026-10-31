package com.dulink.core.ota

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

@Serializable
data class OtaCheckpoint(val token: List<Int>, val mtu: Int = 0, val confirmed: Int = 0, val updatedAt: Long = 0) {
    fun bytes(): ByteArray {
        require(token.size == 32 && token.all { it in 0..255 } && token.any { it != 0 }) { "续传凭据损坏" }
        return token.map { it.toByte() }.toByteArray()
    }
}

interface OtaResumeSession {
    suspend fun load(): OtaCheckpoint?
    suspend fun save(checkpoint: OtaCheckpoint)
    suspend fun clear()
}

/** 凭据与端点/通道/协议/固件内容/升级对象绑定，避免同名文件或BLE/经典地址混用。 */
class OtaResumeStore(private val directory: File) {
    fun session(address: String, transport: String, service: String, mode: BesMode, imageSha: String, options: BesOptions): OtaResumeSession {
        val identity = listOf("bes-resume-v1", address.uppercase(), transport, service.lowercase(), mode.name, imageSha.lowercase(), options.ears.name, options.speed.name).joinToString("|")
        val key = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        val file = File(directory, "$key.json")
        return object : OtaResumeSession {
            override suspend fun load(): OtaCheckpoint? = withContext(Dispatchers.IO) {
                if (!file.exists()) return@withContext null
                Json.decodeFromString<OtaCheckpoint>(file.readText()).also {
                    it.bytes(); require(it.mtu in 0..1024 && it.confirmed >= 0) { "续传记录参数损坏，请清除续传记录" }
                }
            }
            override suspend fun save(checkpoint: OtaCheckpoint) = withContext(Dispatchers.IO) {
                checkpoint.bytes()
                check(directory.isDirectory || directory.mkdirs()) { "无法创建续传记录目录" }
                val temp = File(directory, "$key.tmp")
                java.io.FileOutputStream(temp).use { stream ->
                    stream.write(Json.encodeToString(checkpoint.copy(updatedAt = System.currentTimeMillis())).toByteArray())
                    stream.fd.sync()
                }
                check(temp.renameTo(file)) { "续传记录原子保存失败" }
            }
            override suspend fun clear() = withContext(Dispatchers.IO) { check(!file.exists() || file.delete()) { "无法清除续传记录" }; Unit }
        }
    }
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        directory.listFiles()?.forEach { check(it.delete()) { "无法清除续传记录" } }
    }
}
