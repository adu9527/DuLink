package com.dulink.core.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface CommandDao {
    @Query("SELECT * FROM command_sets ORDER BY id") List<CommandDocument> sets();
    @Insert(onConflict = OnConflictStrategy.REPLACE) void putSet(CommandDocument document);
    @Query("DELETE FROM command_sets WHERE id = :id") void deleteSet(String id);
    @Query("SELECT * FROM sequence_runs ORDER BY startedAt DESC") List<RunDocument> runs();
    @Insert(onConflict = OnConflictStrategy.REPLACE) void putRun(RunDocument document);
    @Query("UPDATE sequence_runs SET status = 'INTERRUPTED' WHERE status IN ('ACTIVE', 'PAUSED')") void interruptRuns();
    @Query("DELETE FROM sequence_runs WHERE id NOT IN (SELECT id FROM sequence_runs ORDER BY startedAt DESC LIMIT 100)") void trimRuns();
    @Query("DELETE FROM sequence_runs WHERE status NOT IN ('ACTIVE', 'PAUSED')") void clearRuns();
}
