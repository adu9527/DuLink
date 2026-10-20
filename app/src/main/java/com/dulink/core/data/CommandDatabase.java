package com.dulink.core.data;

import androidx.room.Database;
import androidx.room.RoomDatabase;

@Database(entities = {CommandDocument.class, RunDocument.class}, version = 1, exportSchema = true)
public abstract class CommandDatabase extends RoomDatabase {
    public abstract CommandDao commands();
}
