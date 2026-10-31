package com.dulink.core.logging

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

class SystemLoggerTest {
    @Test fun clearingContinuesRecordingAndIdleFlushesWithoutNextMessage() = runBlocking {
        val dir = folder.newFolder("clear-idle")
        val logger = SystemLogger(dir)
        logger.user("旧内容"); logger.flush(); logger.clearLogs()
        logger.pageOpened("BES OTA")
        logger.interaction("开始升级")
        kotlinx.coroutines.delay(600)
        val text = dir.listFiles()!!.joinToString("") { it.readText() }
        assertTrue(text.contains("开始升级")); assertTrue(text.contains("page=BES OTA"))
        assertFalse(text.contains("旧内容")); assertTrue(logger.failure.value == null)
        logger.close()
    }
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
        assertTrue("总量不得超过上限", stats.bytes <= 2_100)
        val files = folder.root.walkTopDown().filter { it.isFile && it.name.endsWith(".txt") }.toList()
        assertEquals(stats.files, files.size)
        assertTrue(files.all { it.length() <= 700 })
        assertTrue(files.all { !it.readText().trimStart().startsWith("{") })
        logger.close()
    }

    @Test fun multibyteRecordsIncludeNewlineAndOversizeIsBounded() = runBlocking {
        val dir = folder.newFolder("utf8")
        val logger = SystemLogger(dir, maxFileBytes = 256, maxTotalBytes = 1024)
        repeat(10) { logger.user("中文", "耳机😀".repeat(100)) }
        logger.flush()
        val files = dir.listFiles()!!.toList()
        assertTrue(files.isNotEmpty())
        assertTrue(files.all { it.length() <= 256 })
        assertTrue(files.sumOf { it.length() } <= 1024)
        assertTrue(files.all { it.readText().contains("已截断") && !it.readText().contains('\ufffd') })
        logger.close()
    }

    @Test fun restartsAtSameTimestampNeverOverwriteAndLegacyStillExports() = runBlocking {
        val dir = folder.newFolder("restart")
        java.io.File(dir, "dulink-20230101-000000-0001.jsonl").writeText("""{"t":1700000000000,"lvl":"USER","act":"旧日志保留"}""" + "\n")
        val first = SystemLogger(dir, clock = { 1_700_000_000_000L })
        first.user("第一次启动"); first.flush(); first.close()
        val second = SystemLogger(dir, clock = { 1_700_000_000_000L })
        second.user("第二次启动"); second.flush()
        val output = ByteArrayOutputStream()
        second.exportText(output)
        val text = output.toString("UTF-8")
        assertTrue(text.contains("第一次启动")); assertTrue(text.contains("第二次启动")); assertTrue(text.contains("旧日志保留"))
        assertEquals(1, dir.listFiles()!!.count { it.extension == "txt" })
        second.close()
    }

    @Test fun restartAcrossDatesAppendsUntilNextRecordExceedsShardLimit() = runBlocking {
        val dir = folder.newFolder("resume-shard")
        val original = java.io.File(dir, "dulink-20230101-000000-0001.txt")
        original.writeText("旧日志\n")
        val first = SystemLogger(dir, maxFileBytes = 1024, maxTotalBytes = 4096, clock = { 1_700_000_000_123L })
        first.user("毫秒记录", fields = mapOf("t" to "0")); first.flush(); first.close()
        assertEquals(1, dir.listFiles()!!.size)
        val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.ROOT).format(java.util.Date(1_700_000_000_123L))
        assertTrue(original.readLines().any { it.startsWith("$time [USER]") && it.contains("毫秒记录") })
        val second = SystemLogger(dir, maxFileBytes = 1024, maxTotalBytes = 4096, clock = { 1_700_086_400_456L })
        second.user("跨天续写"); second.flush()
        assertEquals(1, dir.listFiles()!!.size)
        assertTrue(original.readText().contains("跨天续写"))
        repeat(20) { second.user("填满分片", "x".repeat(100)) }
        second.flush()
        assertTrue(dir.listFiles()!!.size > 1)
        assertTrue(dir.listFiles()!!.all { it.length() <= 1024 })
        second.close()
    }

    @Test fun restartAfterPartialLineAddsSeparatorWithoutNewShard() = runBlocking {
        val dir = folder.newFolder("partial-line")
        val original = java.io.File(dir, "dulink-20230101-000000-0001.txt")
        original.writeText("上次未完整刷新")
        val logger = SystemLogger(dir)
        logger.user("本次启动"); logger.flush()
        assertEquals(1, dir.listFiles()!!.size)
        assertTrue(original.readText().startsWith("上次未完整刷新\n"))
        assertTrue(original.readLines().drop(1).all { Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3} .*" ).matches(it) })
        logger.close()
    }

    @Test fun exportsShareCapacityButAreNotRecursivelyMerged() = runBlocking {
        val dir = folder.newFolder("exports")
        val logger = SystemLogger(dir, maxFileBytes = 1024, maxTotalBytes = 4096)
        logger.user("唯一内容", "TXT 测试"); logger.flush()
        java.io.File(dir, "dulink-logs-old.txt").writeText("旧导出内容不应再次合并")
        val output = ByteArrayOutputStream(); logger.exportText(output)
        assertTrue(!output.toString("UTF-8").contains("旧导出内容不应再次合并"))
        java.io.File(dir, "dulink-logs-old.txt").writeText("x".repeat(5000))
        logger.refreshStats()
        assertTrue(dir.listFiles()!!.sumOf { it.length() } <= 4096)
        logger.close()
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
