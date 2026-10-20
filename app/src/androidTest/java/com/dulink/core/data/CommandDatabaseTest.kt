package com.dulink.core.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import com.dulink.core.commands.*
import kotlinx.coroutines.runBlocking

@RunWith(AndroidJUnit4::class)
class CommandDatabaseTest {
    @Test fun importConflictCopyUpdateAndProcessRecovery() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = CommandRepository(context, "command-test-${java.util.UUID.randomUUID()}.db")
        repository.initialize()
        val set = CommandSet("dulink.commandset/1", "source", "合成测试", commands = listOf(Command("cmd", "合成指令", "01", "HEX")))
        repository.import(set, ImportChoice.NEW)
        try { repository.import(set.copy(name = "不得覆盖"), ImportChoice.NEW); fail("相同 ID 应拒绝") } catch (_: IllegalStateException) { }
        assertEquals("合成测试", repository.sets.value.single().name)
        val copy = repository.import(set, ImportChoice.COPY, "合成副本")
        assertNotEquals(set.id, copy.id); assertEquals("合成副本", copy.name)
        repository.import(set.copy(name = "明确更新"), ImportChoice.UPDATE)
        assertEquals("明确更新", repository.sets.value.first { it.id == set.id }.name)
        repository.save(RunRecord("interrupted", "合成运行", 1, "PAUSED"))
        repository.initialize()
        assertEquals("INTERRUPTED", repository.runs.value.single().status)
        assertEquals(2, repository.sets.value.size)
    }
    @Test fun transactionRollbackRecoveryAndRetention() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, CommandDatabase::class.java).build()
        try {
            val dao = db.commands()
            dao.putSet(CommandDocument().apply { id = "original"; json = "original" })
            try {
                db.runInTransaction { dao.putSet(CommandDocument().apply { id = "original"; json = "changed" }); dao.putSet(CommandDocument().apply { id = "partial" }); error("模拟事务失败") }
                fail("应回滚")
            } catch (_: IllegalStateException) { }
            assertEquals(1, dao.sets().size); assertEquals("original", dao.sets()[0].json)
            repeat(105) { i -> dao.putRun(RunDocument().apply { id = "run-$i"; startedAt = i.toLong(); status = if (i == 104) "PAUSED" else "ACTIVE"; json = "{}" }) }
            dao.trimRuns(); assertEquals(100, dao.runs().size)
            dao.interruptRuns(); assertTrue(dao.runs().all { it.status == "INTERRUPTED" })
            dao.clearRuns(); assertTrue(dao.runs().isEmpty())
        } finally { db.close() }
    }
}
