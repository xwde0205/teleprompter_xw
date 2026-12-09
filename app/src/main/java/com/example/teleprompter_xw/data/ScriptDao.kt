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

    @Query("DELETE FROM scripts WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 标记完整滚动完成（从头到尾滚过一遍） */
    @Query("UPDATE scripts SET completedAt = :time WHERE id = :id")
    suspend fun markCompleted(id: Long, time: Long)

    /** 取消完成标记 */
    @Query("UPDATE scripts SET completedAt = 0 WHERE id = :id")
    suspend fun clearCompleted(id: Long)
}
