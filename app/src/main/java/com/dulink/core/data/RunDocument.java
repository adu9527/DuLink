package com.dulink.core.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "sequence_runs")
public class RunDocument {
    @PrimaryKey @NonNull public String id = "";
    public long startedAt;
    @NonNull public String status = "ACTIVE";
    @NonNull public String json = "";
}
