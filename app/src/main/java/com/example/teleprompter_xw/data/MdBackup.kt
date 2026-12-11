package com.example.teleprompter_xw.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * .md 备份格式（导入/导出共用同一份定义），按 Markdown 语法组织，直接阅读友好：
 *
 * ```
 * ---
 * exported: 2026-12-11 14:20
 * count: 2
 * ---
 *
 * # 不羁提词器_备份_20261211_1402
 *
 * ## 分组名
 *
 * ### 稿件标题
 * <!-- tp:meta created="2026-12-10 09:30" updated="2026-12-11 08:00" completed="2026-12-11 08:05" -->
 * 正文……（原样保留）
 *
 * ### 第二篇标题
 * <!-- tp:meta created="…" updated="…" -->
 * ……
 * ```
 *
 * - 分组 = `## 分组名` 章节；未分组稿件统一放 `## 未分组` 章节下
 * - 稿件标题 = `### 标题`；正文紧随其后
 * - 标题下一行的 HTML 注释记录创建/修改/完成时间（渲染时不可见，时间为人类可读格式）
 * - 导入时若文件里没有 `### ` 标题，则把整个文件当作一篇普通 .md 口播稿导入（标题取文件名）
 */

/** 导出文件里表示「未分组」的章节名 */
internal const val MD_UNGROUPED_HEADING = "未分组"

/** 从 .md 解析出的一篇稿件（时间戳为 0 表示未知，入库时补当前时间） */
internal data class MdScriptParsed(
    val title: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long,
    val group: String = ""
)

/** tp:meta 注释里的 key="value" 属性 */
private val MD_META_ATTR = Regex("([A-Za-z_]+)=\"([^\"]*)\"")

private val MD_TIME_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

/** 毫秒时间戳 → 人类可读时间 */
private fun formatMs(ms: Long): String =
    MD_TIME_FMT.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** 人类可读时间 → 毫秒 */
private fun parseTimeValue(v: String): Long =
    runCatching {
        LocalDateTime.parse(v.trim(), MD_TIME_FMT)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }.getOrDefault(0L)

/** 导出：全部稿件 → 单个 .md 备份文本（Markdown 结构，分组为 ## 章节；一级标题用备份文件名） */
internal fun buildMarkdownBackup(scripts: List<ScriptEntity>, fileName: String): String {
    val sb = StringBuilder()
    // YAML front matter：导出时间与篇数
    sb.append("---\n")
    sb.append("exported: ").append(formatMs(System.currentTimeMillis())).append("\n")
    sb.append("count: ").append(scripts.size).append("\n")
    sb.append("---\n\n")
    sb.append("# ").append(fileName.removeSuffix(".md").trim().ifBlank { "Scripts Backup" }).append("\n\n")
    // 按分组分章节；未分组统一收进「未分组」章节（组内保持传入顺序）
    val byGroup = scripts.groupBy { it.groupName.trim().ifBlank { MD_UNGROUPED_HEADING } }
    byGroup.forEach { (group, list) ->
        sb.append("## ").append(group).append("\n\n")
        list.forEach { s ->
            sb.append("### ").append(s.title.replace("\n", " ").trim()).append("\n")
            sb.append("<!-- tp:meta created=\"").append(formatMs(s.createdAt))
                .append("\" updated=\"").append(formatMs(s.updatedAt))
            if (s.completedAt > 0) {
                sb.append("\" completed=\"").append(formatMs(s.completedAt))
            }
            sb.append("\" -->\n")
            sb.append(s.content.trim())
            sb.append("\n\n")
        }
    }
    return sb.toString()
}

/** 导入：.md 文本 → 稿件列表。没有 `### ` 标题时整体作为一篇普通文稿 */
internal fun parseMarkdownBackup(text: String, fallbackTitle: String): List<MdScriptParsed> {
    // 跳过文件开头的 YAML front matter（--- ... ---）
    val lines = text.lines().toMutableList()
    if (lines.firstOrNull()?.trim() == "---") {
        val end = lines.drop(1).indexOfFirst { it.trim() == "---" }
        if (end >= 0) {
            lines.subList(0, end + 2).clear()
        }
    }
    if (lines.none { it.startsWith("### ") }) {
        val content = lines.joinToString("\n").trim()
        if (content.isEmpty()) return emptyList()
        return listOf(MdScriptParsed(fallbackTitle, content, 0L, 0L, 0L))
    }

    /** 从 /data/data…/MdBackup 解析出的单篇稿件 */
    data class Draft(
        var title: String = "",
        var content: StringBuilder = StringBuilder(),
        var createdAt: Long = 0L,
        var updatedAt: Long = 0L,
        var completedAt: Long = 0L,
        var group: String = ""
    )

    val parsed = mutableListOf<MdScriptParsed>()
    var current: Draft? = null
    var group = ""

    fun closeCurrent() {
        current?.let { d ->
            val content = d.content.toString().trim()
            if (content.isNotEmpty()) {
                parsed += MdScriptParsed(
                    title = d.title,
                    content = content,
                    createdAt = d.createdAt,
                    updatedAt = d.updatedAt,
                    completedAt = d.completedAt,
                    group = d.group
                )
            }
            current = null
        }
    }

    lines.forEach { line ->
        when {
            // 分组章节（## 不匹配 ###，因为第三字符是 # 而非空格）
            line.startsWith("## ") && !line.startsWith("### ") -> {
                closeCurrent()
                val g = line.removePrefix("## ").trim()
                group = if (g == MD_UNGROUPED_HEADING || g.equals("Ungrouped", ignoreCase = true)) "" else g
            }
            // 稿件标题
            line.startsWith("### ") -> {
                closeCurrent()
                current = Draft(title = line.removePrefix("### ").trim(), group = group)
            }
            // 当前稿件元数据注释（必须是稿件的下一行，允许中间隔空行）
            line.contains("tp:meta") && current?.content?.isBlank() == true -> {
                val d = current ?: return@forEach
                MD_META_ATTR.findAll(line).forEach { a ->
                    val v = a.groupValues[2]
                    when (a.groupValues[1].lowercase()) {
                        "created" -> d.createdAt = parseTimeValue(v)
                        "updated" -> d.updatedAt = parseTimeValue(v)
                        "completed" -> d.completedAt = parseTimeValue(v)
                    }
                }
            }
            // 其余行都算正文（直到下一个 ## / ### 章节）；标题后未出现 meta 前的空行先不收
            else -> {
                if (line.isBlank() && current?.content?.isBlank() == true) return@forEach
                if (line.startsWith("# ") || line.contains("tp:meta")) {
                    // 文件头 / 顶层 meta 注释：不属于任何稿件正文，跳过
                    if (current == null) return@forEach
                }
                (current ?: return@forEach).content.appendLine(line)
            }
        }
    }
    closeCurrent()
    return parsed
}
