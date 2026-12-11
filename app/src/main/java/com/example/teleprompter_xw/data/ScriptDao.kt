package com.example.teleprompter_xw.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScriptDao {
    @Query("SELECT * FROM scripts ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ScriptEntity>>

    @Query("SELECT * FROM scripts ORDER BY updatedAt DESC")
    suspend fun getAll(): List<ScriptEntity>

    @Query("SELECT * FROM scripts WHERE id = :id")
    suspend fun getById(id: Long): ScriptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(script: ScriptEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(scripts: List<ScriptEntity>)

    @Query("DELETE FROM scripts WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 标记完整滚动完成（从头到尾滚过一遍） */
    @Query("UPDATE scripts SET completedAt = :time WHERE id = :id")
    suspend fun markCompleted(id: Long, time: Long)

    /** 取消完成标记 */
    @Query("UPDATE scripts SET completedAt = 0 WHERE id = :id")
    suspend fun clearCompleted(id: Long)

    /** 置顶 / 取消置顶 */
    @Query("UPDATE scripts SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    /** 记住滚动进度（断点续播，0–1） */
    @Query("UPDATE scripts SET lastProgress = :progress WHERE id = :id")
    suspend fun updateProgress(id: Long, progress: Float)

    /** 移动到分组（空字符串 = 移出分组） */
    @Query("UPDATE scripts SET groupName = :group WHERE id = :id")
    suspend fun setGroup(id: Long, group: String)

    /** 组内稿件全部移入未分组（删除分组时调用） */
    @Query("UPDATE scripts SET groupName = '' WHERE groupName = :name")
    suspend fun clearGroup(name: String)

    /** 全部分组（分组管理表） */
    @Query("SELECT * FROM script_groups ORDER BY name COLLATE NOCASE")
    fun observeGroupEntities(): Flow<List<GroupEntity>>

    /** 新建分组（同名忽略） */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroup(group: GroupEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroups(groups: List<GroupEntity>)

    /** 删除分组 */
    @Query("DELETE FROM script_groups WHERE name = :name")
    suspend fun deleteGroupByName(name: String)
}
