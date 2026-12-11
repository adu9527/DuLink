package com.dulink.core.data

import android.content.Context
import android.net.Uri
import androidx.room.Room
import com.dulink.core.commands.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

enum class ImportChoice { NEW, COPY, UPDATE }

class CommandRepository(private val context: Context, databaseName: String = "commands.db") : RunStore {
    private val database = Room.databaseBuilder(context, CommandDatabase::class.java, databaseName).build()
    private val dao = database.commands()
    private val mutableSets = MutableStateFlow<List<CommandSet>>(emptyList())
    val sets = mutableSets.asStateFlow()
    private val mutableRuns = MutableStateFlow<List<RunRecord>>(emptyList())
    val runs = mutableRuns.asStateFlow()
    private val initialized = CompletableDeferred<Unit>()
    suspend fun initialize() = withContext(Dispatchers.IO) {
        try { dao.interruptRuns(); refresh(); initialized.complete(Unit) }
        catch (e: Exception) { initialized.completeExceptionally(e); throw e }
    }
    private fun refresh() {
        mutableSets.value = dao.sets().map { CommandCodec.decode(it.json) }
        mutableRuns.value = dao.runs().map { CommandCodec.json.decodeFromString<RunRecord>(it.json).copy(status = it.status) }
    }
    suspend fun import(set: CommandSet, choice: ImportChoice, copyName: String = set.name): CommandSet = withContext(Dispatchers.IO) {
        initialized.await()
        val target = if (choice == ImportChoice.COPY) set.copy(id = UUID.randomUUID().toString(), name = copyName) else set
        val encoded = CommandCodec.encode(target)
        require(encoded.toByteArray().size <= CommandCodec.MAX_FILE) { "指令集超过 1 MiB" }
        database.runInTransaction {
            val existing = dao.sets()
            val exists = existing.any { it.id == target.id }
            check(choice == ImportChoice.UPDATE && exists || choice != ImportChoice.UPDATE && !exists) { "指令集已变化，请重新预览导入" }
            check(exists || existing.size < 50) { "本机最多保存 50 组，请先删除不用的指令集" }
            dao.putSet(CommandDocument().apply { id = target.id; json = encoded })
        }
        refresh(); target
    }
    suspend fun delete(id: String) = withContext(Dispatchers.IO) { initialized.await(); dao.deleteSet(id); refresh() }

    /** 批量删除指令集；一个事务内完成，避免中途失败留下半删状态。 */
    suspend fun deleteAll(ids: Collection<String>) = withContext(Dispatchers.IO) {
        initialized.await()
        if (ids.isNotEmpty()) database.runInTransaction { ids.forEach { dao.deleteSet(it) } }
        refresh()
    }

    /**
     * 按名称删除指令集，用于清理早期版本遗留的合成示例。
     * 名称需完整匹配，避免误删用户自建集合。
     * @return 删除数量。
     */
    suspend fun deleteSetsByName(name: String): Int = withContext(Dispatchers.IO) {
        initialized.await()
        val targets = dao.sets().filter { document ->
            runCatching { CommandCodec.decode(document.json).name == name }.getOrDefault(false)
        }
        if (targets.isEmpty()) return@withContext 0
        database.runInTransaction { targets.forEach { dao.deleteSet(it.id) } }
        refresh()
        targets.size
    }

    /**
     * 首次启动写入内置指令集。
     *
     * 已有同 ID 集合、或本机已达 50 组上限时跳过；不覆盖任何用户数据。
     * @return 是否真的写入。
     */
    suspend fun ensureSeed(set: CommandSet): Boolean = withContext(Dispatchers.IO) {
        initialized.await()
        val existing = dao.sets()
        if (existing.any { it.id == set.id } || existing.size >= 50) return@withContext false
        val encoded = CommandCodec.encode(set)
        require(encoded.toByteArray().size <= CommandCodec.MAX_FILE) { "内置指令集超过 1 MiB" }
        database.runInTransaction {
            dao.putSet(CommandDocument().apply { id = set.id; json = encoded })
        }
        refresh()
        true
    }

    /** 把 SPP 手动输入的一条命令追加到已有指令集。 */
    suspend fun appendCommand(
        setId: String,
        label: String,
        payload: String,
        encoding: String,
        lineEnding: String,
    ): CommandSet = withContext(Dispatchers.IO) {
        initialized.await()
        val document = dao.sets().firstOrNull { it.id == setId } ?: error("指令集不存在")
        val set = CommandCodec.decode(document.json)
        check(set.commands.size < 200) { "单个指令集最多 200 条指令" }
        val command = Command(
            id = "cmd_" + UUID.randomUUID().toString().replace("-", "").take(12),
            label = label.trim(),
            payload = payload,
            encoding = encoding,
            lineEnding = lineEnding,
        )
        val updated = set.copy(commands = set.commands + command)
        CommandCodec.validate(updated)
        val encoded = CommandCodec.encode(updated)
        require(encoded.toByteArray().size <= CommandCodec.MAX_FILE) { "指令集超过 1 MiB" }
        database.runInTransaction {
            dao.putSet(CommandDocument().apply { id = updated.id; json = encoded })
        }
        refresh()
        updated
    }

    /** 新建一个只含当前命令的指令集。 */
    suspend fun createSetWithCommand(
        name: String,
        label: String,
        payload: String,
        encoding: String,
        lineEnding: String,
    ): CommandSet {
        val cleanName = name.trim().take(120)
        require(cleanName.isNotEmpty()) { "指令集名称不能为空" }
        val set = CommandSet(
            schema = "dulink.commandset/1",
            id = "set_" + UUID.randomUUID().toString().replace("-", "").take(16),
            name = cleanName,
            vendor = null,
            transportScope = null,
            commands = listOf(
                Command(
                    id = "cmd_" + UUID.randomUUID().toString().replace("-", "").take(12),
                    label = label.trim(),
                    payload = payload,
                    encoding = encoding,
                    lineEnding = lineEnding,
                ),
            ),
            sequences = emptyList(),
        )
        CommandCodec.validate(set)
        import(set, ImportChoice.NEW)
        return set
    }

    suspend fun read(uri: Uri): CommandSet = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer, 0, minOf(buffer.size, CommandCodec.MAX_FILE + 1 - output.size()))
                if (count < 0) break
                output.write(buffer, 0, count)
                if (output.size() > CommandCodec.MAX_FILE) break
            }
            output.toByteArray()
        } ?: error("无法读取文件")
        require(bytes.size <= CommandCodec.MAX_FILE) { "文件超过 1 MiB" }
        CommandCodec.decode(bytes.toString(Charsets.UTF_8))
    }
    suspend fun export(uri: Uri, set: CommandSet) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(CommandCodec.encode(set).toByteArray()) } ?: error("无法写入文件")
    }
    override suspend fun save(record: RunRecord) = withContext(Dispatchers.IO) {
        initialized.await()
        database.runInTransaction {
            dao.putRun(RunDocument().apply { id = record.id; startedAt = record.startedAt; status = record.status; json = CommandCodec.json.encodeToString(record) })
            dao.trimRuns()
        }
        refresh()
    }
    suspend fun clearHistory() = withContext(Dispatchers.IO) { initialized.await(); dao.clearRuns(); refresh() }
}
