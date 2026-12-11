package com.example.teleprompter_xw.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.teleprompter_xw.R
import com.example.teleprompter_xw.data.AppDatabase
import com.example.teleprompter_xw.data.GroupEntity
import com.example.teleprompter_xw.data.OverlayConfig
import com.example.teleprompter_xw.data.OverlayConfigRepository
import com.example.teleprompter_xw.data.ScriptEntity
import com.example.teleprompter_xw.data.buildMarkdownBackup
import com.example.teleprompter_xw.data.parseMarkdownBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 标题留空时，取文稿第一行非空文字（最多 20 字）作为标题 */
internal fun deriveScriptTitle(content: String, fallback: String): String {
    val firstLine = content.lines().firstOrNull { it.isNotBlank() }?.trim() ?: ""
    return firstLine.take(20).ifBlank { fallback }
}

/** 去空白归一化（用于剪贴板导入查重） */
internal fun normalizeScriptForDedup(text: String): String =
    text.filterNot { it.isWhitespace() }

class ScriptViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.get(app).scriptDao()
    val configRepository = OverlayConfigRepository(app)

    val scripts: StateFlow<List<ScriptEntity>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 全部分组名（首页筛选菜单用） */
    val groups: StateFlow<List<String>> = dao.observeGroupEntities()
        .map { list -> list.map { it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val overlayConfig: StateFlow<OverlayConfig> = configRepository.configFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OverlayConfig())

    suspend fun getScript(id: Long): ScriptEntity? = dao.getById(id)

    /** 标题留空时，取文稿第一行非空文字（最多 20 字）作为标题 */
    private fun deriveTitle(content: String): String =
        deriveScriptTitle(content, getApplication<Application>().getString(R.string.untitled))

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
            val existing = withContext(Dispatchers.Default) {
                val normalized = normalizeScriptForDedup(text)
                dao.getAll().firstOrNull {
                    normalizeScriptForDedup(it.content) == normalized
                }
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

    /** 置顶 / 取消置顶 */
    fun setPinned(id: Long, pinned: Boolean) {
        viewModelScope.launch { dao.setPinned(id, pinned) }
    }

    /** 移动到分组（空字符串 = 移出分组）；新分组名自动建档 */
    fun setGroup(id: Long, group: String) {
        val name = group.trim()
        viewModelScope.launch {
            if (name.isNotEmpty()) dao.insertGroup(GroupEntity(name = name))
            dao.setGroup(id, name)
        }
    }

    /** 新建分组（同名忽略） */
    fun createGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { dao.insertGroup(GroupEntity(name = trimmed)) }
    }

    /** 删除分组：组内稿件全部移入未分组 */
    fun deleteGroup(name: String) {
        viewModelScope.launch {
            dao.deleteGroupByName(name)
            dao.clearGroup(name)
        }
    }

    /** 导出全部稿件为 .md 备份文本（回调 count 与 markdown 内容；fileName 写进一级标题） */
    fun exportAll(fileName: String, onReady: (count: Int, markdown: String) -> Unit) {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { dao.getAll() }
            onReady(list.size, withContext(Dispatchers.Default) { buildMarkdownBackup(list, fileName) })
        }
    }

    /**
     * 从 .md 文件导入：支持「整库备份」（## 分组 / ### 标题结构，逐篇去重导入）
     * 和「单篇普通文稿」（整体导入一篇，标题取文件名）。
     */
    fun importFromMd(text: String, fallbackTitle: String, onResult: (imported: Int, total: Int) -> Unit) {
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.Default) { parseMarkdownBackup(text, fallbackTitle) }
            if (parsed.isEmpty()) {
                onResult(0, 0)
                return@launch
            }
            val existing = withContext(Dispatchers.Default) {
                dao.getAll().mapTo(mutableSetOf()) { normalizeScriptForDedup(it.content) }
            }
            // 备份里携带的分组先建档（含空分组也能恢复），保证分组不丢
            val newGroups = parsed.map { it.group.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .map { GroupEntity(name = it) }
            if (newGroups.isNotEmpty()) dao.insertGroups(newGroups)
            val now = System.currentTimeMillis()
            val toInsert = mutableListOf<ScriptEntity>()
            for (p in parsed) {
                val norm = normalizeScriptForDedup(p.content)
                if (norm in existing) continue
                existing += norm
                toInsert += ScriptEntity(
                    title = p.title.ifBlank { deriveTitle(p.content) },
                    content = p.content,
                    createdAt = if (p.createdAt > 0) p.createdAt else now,
                    updatedAt = if (p.updatedAt > 0) p.updatedAt else now,
                    completedAt = p.completedAt,
                    groupName = p.group.trim()
                )
            }
            if (toInsert.isNotEmpty()) dao.upsertAll(toInsert)
            onResult(toInsert.size, parsed.size)
        }
    }
}
