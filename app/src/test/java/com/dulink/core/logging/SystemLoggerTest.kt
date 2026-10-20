package com.dulink.core.logging

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

class SystemLoggerTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun rotatesShardsAndEnforcesTotalCap() = runBlocking {
        var now = 1_700_000_000_000L
        val logger = SystemLogger(
            directory = folder.newFolder("logs"),
            maxFileBytes = 700,
            maxTotalBytes = 2_100,
            clock = { now++ },
            appLabel = "DuLink test",
            deviceLabel = "unit-test",
        )
        repeat(120) { index ->
            logger.user("操作 $index", "payload-" + "x".repeat(60))
        }
        logger.flush()
        val stats = logger.refreshStats()
        assertTrue("应产生多个分片", stats.files > 1)
        assertTrue("总量不得超过上限（允许当前分片略超）", stats.bytes <= 2_100 + 700)
        val files = folder.root.walkTopDown().filter { it.isFile && it.name.endsWith(".jsonl") }.toList()
        assertEquals(stats.files, files.size)
        assertTrue(files.all { it.length() <= 700 + 200 })
    }

    @Test
    fun exportsHumanReadableTextAndClears() = runBlocking {
        val logger = SystemLogger(
            directory = folder.newFolder("logs"),
            maxFileBytes = 4096,
            maxTotalBytes = 8192,
            clock = { 1_700_000_000_000L },
            appLabel = "DuLink test",
            deviceLabel = "unit-test",
        )
        logger.user("打开页面", "扫描", mapOf("route" to "Scan"))
        logger.error("连接失败", "平台状态码 19", mapOf("hex" to "55 AA"))
        logger.flush()
        val output = ByteArrayOutputStream()
        val bytes = logger.exportText(output)
        assertTrue(bytes > 0)
        val text = output.toString(Charsets.UTF_8.name())
        assertTrue(text.contains("DuLink 系统日志"))
        assertTrue(text.contains("打开页面"))
        assertTrue(text.contains("连接失败"))
        assertTrue(text.contains("hex=55 AA"))

        logger.clearLogs()
        val stats = logger.refreshStats()
        assertEquals(0, stats.files)
        assertEquals(0L, stats.bytes)
        logger.close()
    }
}
