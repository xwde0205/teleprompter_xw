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

    fun save(id: Long?, title: String, content: String, onDone: () -> Unit) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (id == null) {
                dao.upsert(
                    ScriptEntity(
                        title = title.ifBlank { deriveTitle(content) },
                        content = content,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            } else {
                val existing = dao.getById(id) ?: return@launch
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
            }
            onDone()
        }
    }

    /** 手动标记已完成（completedAt = 当前时间），归入「已完成」页签 */
    fun markCompleted(id: Long) {
        viewModelScope.launch { dao.markCompleted(id, System.currentTimeMillis()) }
    }

    /** 微信等外部分享导入时的标题预览：分享标题优先，否则取正文首行 */
    fun previewImportTitle(subject: String?, text: String): String =
        subject?.trim()?.takeUnless { it.isEmpty() } ?: deriveTitle(text)

    /**
     * 外部分享导入：内容去空白比对去重，完全相同则不重复建（返回已有条目 id + existed=true）。
     * 新条目直接入库，标题取分享标题或正文首行，落在「稿件」页签顶部。
     */
    fun importSharedText(text: String, subject: String?, onResult: (id: Long, alreadyExists: Boolean) -> Unit) {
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
                    title = previewImportTitle(subject, text),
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

    /** 取消完整滚动完成标记（completedAt 置 0） */
    fun clearCompleted(id: Long) {
        viewModelScope.launch { dao.clearCompleted(id) }
    }
}
