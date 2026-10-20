package com.dulink.core.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "command_sets")
public class CommandDocument {
    @PrimaryKey @NonNull public String id = "";
    @NonNull public String json = "";
}
