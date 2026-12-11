package com.example.teleprompter_xw.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.data.AppDatabase
import com.example.teleprompter_xw.data.ScriptEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ScriptViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.get(app).scriptDao()

    val scripts: StateFlow<List<ScriptEntity>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun getScript(id: Long): ScriptEntity? = dao.getById(id)

    /** 标题留空时，取文稿第一行非空文字（最多 20 字）作为标题 */
    private fun deriveTitle(content: String): String {
        val firstLine = content.lines().firstOrNull { it.isNotBlank() }?.trim() ?: ""
        return firstLine.take(20).ifBlank { getApplication<Application>().getString(R.string.untitled) }
    }

    /** 保存（手动保存按钮）：完成后回调稿件 id */
    fun save(id: Long?, title: String, content: String, onDone: (Long) -> Unit) {
        viewModelScope.launch { onDone(saveDraft(id, title, content)) }
    }

    /**
     * 保存并返回稿件 id（自动保存草稿用，挂起函数）。
     * 标题留空时取正文首行；改稿自动重置完成标记（仅改标题不重置）。
     */
    suspend fun saveDraft(id: Long?, title: String, content: String): Long {
        val now = System.currentTimeMillis()
        return if (id == null) {
            dao.upsert(
                ScriptEntity(
                    title = title.ifBlank { deriveTitle(content) },
                    content = content,
                    createdAt = now,
                    updatedAt = now
                )
            )
        } else {
            val existing = dao.getById(id) ?: return id
            // 改稿自动重置完成标记：文稿内容变了，之前的「已完成」作废（仅改标题不重置）
            val contentChanged = existing.content != content
            dao.upsert(
                existing.copy(
                    title = title.ifBlank { deriveTitle(content) },
                    content = content,
                    updatedAt = now,
                    completedAt = if (contentChanged) 0L else existing.completedAt
                )
            )
            id
        }
    }

    /** 手动标记已完成（completedAt = 当前时间），归入「已完成」页签 */
    fun markCompleted(id: Long) {
        viewModelScope.launch { dao.markCompleted(id, System.currentTimeMillis()) }
    }

    /** 剪贴板导入时的标题预览：取正文首行（最多 20 字） */
    fun previewImportTitle(text: String): String = deriveTitle(text)

    /**
     * 剪贴板导入：内容去空白比对去重，完全相同则不重复建（返回已有条目 id + existed=true）。
     * 新条目直接入库，标题取正文首行，落在「稿件」页签顶部。
     */
    fun importClipboardText(text: String, onResult: (id: Long, alreadyExists: Boolean) -> Unit) {
        viewModelScope.launch {
            val normalized = text.filterNot { it.isWhitespace() }
            val existing = dao.getAll().firstOrNull {
                it.content.filterNot { c -> c.isWhitespace() } == normalized
            }
            if (existing != null) {
                onResult(existing.id, true)
                return@launch
            }
            val now = System.currentTimeMillis()
            val id = dao.upsert(
                ScriptEntity(
                    title = previewImportTitle(text),
                    content = text.trim(),
                    createdAt = now,
                    updatedAt = now
                )
            )
            onResult(id, false)
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch { dao.deleteById(id) }
    }

    /** 撤销删除：按原实体（含原 id/时间戳/完成标记）重新入库 */
    fun restore(script: ScriptEntity) {
        viewModelScope.launch { dao.upsert(script) }
    }

    /** 取消完整滚动完成标记（completedAt 置 0） */
    fun clearCompleted(id: Long) {
        viewModelScope.launch { dao.clearCompleted(id) }
    }
}
