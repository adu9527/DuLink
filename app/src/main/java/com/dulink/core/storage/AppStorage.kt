package com.dulink.core.storage

import android.content.Context
import java.io.File
import java.util.Locale

/**
 * DuLink 固定存储布局：应用外部文件目录下的 log / bin。
 *
 * 不申请全盘存储权限，也不使用系统文件选择器决定日志去向。
 * 外部目录不可用时退回内部 filesDir，保证功能不中断。
 */
object AppStorage {
    const val LOG_DIR = "log"
    const val BIN_DIR = "bin"

    fun root(context: Context): File = context.getExternalFilesDir(null) ?: context.filesDir

    fun dir(context: Context, name: String): File = File(root(context), name).also { runCatching { it.mkdirs() } }

    fun logs(context: Context): File = dir(context, LOG_DIR)

    fun bins(context: Context): File = dir(context, BIN_DIR)

    fun rootPath(context: Context): String = root(context).absolutePath

    fun displayPath(context: Context): String = root(context).absolutePath

    /** 把旧版内部 files/system-logs 迁移到固定 log 目录；同名文件不覆盖。 */
    fun migrateLegacyLogs(context: Context) {
        val legacy = File(context.filesDir, "system-logs")
        val files = legacy.listFiles { file -> file.isFile && file.name.endsWith(".jsonl") } ?: return
        val target = logs(context)
        files.forEach { source ->
            val destination = File(target, source.name)
            if (destination.exists()) {
                source.delete()
            } else {
                runCatching {
                    source.copyTo(destination, overwrite = false)
                    if (destination.length() == source.length()) source.delete()
                }
            }
        }
        runCatching { if (legacy.listFiles().isNullOrEmpty()) legacy.delete() }
    }

    /** 只保留文件名，去掉路径分隔符和 Android/Windows 文件系统不接受的控制字符。 */
    fun safeFileName(raw: String, fallback: String = "firmware.bin"): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().take(96)
        if (cleaned.isBlank()) return fallback
        return if (cleaned.lowercase(Locale.ROOT).endsWith(".bin")) cleaned else "$cleaned.bin"
    }

    /** 在 bin 目录中生成不覆盖已有文件的路径；内容相同则由调用方复用。 */
    fun uniqueBinFile(context: Context, fileName: String): File {
        val dir = bins(context)
        val safe = safeFileName(fileName)
        var candidate = File(dir, safe)
        if (!candidate.exists()) return candidate
        val stem = safe.removeSuffix(".bin")
        var index = 2
        while (candidate.exists()) {
            candidate = File(dir, "$stem-$index.bin")
            index++
        }
        return candidate
    }
}
