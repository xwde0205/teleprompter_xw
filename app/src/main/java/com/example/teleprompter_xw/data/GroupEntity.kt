package com.example.teleprompter_xw.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 稿件分组（独立表，支持空分组；删除分组时组内稿件移入未分组） */
@Entity(
    tableName = "script_groups",
    indices = [Index(value = ["name"], unique = true)]
)
data class GroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)
