package com.example.teleprompter_xw.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 口播稿件 */
@Entity(tableName = "scripts")
data class ScriptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0,  // 最近一次从头到尾完整滚动完成的时间戳（0 = 未完成）
    val pinned: Boolean = false, // 是否置顶（首页排序时置顶条目排最前）
    val lastProgress: Float = 0f, // 上次滚动进度（0–1，断点续播用；滚完/回到开头归 0）
    val groupName: String = ""    // 所属分组（空 = 未分组）
)
