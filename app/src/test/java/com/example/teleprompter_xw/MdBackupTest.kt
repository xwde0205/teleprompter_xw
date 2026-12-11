package com.example.teleprompter_xw

import com.example.teleprompter_xw.data.ScriptEntity
import com.example.teleprompter_xw.data.buildMarkdownBackup
import com.example.teleprompter_xw.data.parseMarkdownBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MdBackupTest {

    @Test
    fun backupRoundTrip_preservesGroupsTitlesContentAndTimestamps() {
        // Use minute-aligned timestamps because backup format has minute precision
        val created = 1796956200000L // exact minute
        val updated = created + 120_000L
        val completed = created + 300_000L
        val scripts = listOf(
            ScriptEntity(
                id = 1,
                title = "开场白",
                content = "大家好，今天聊一个话题。",
                createdAt = created,
                updatedAt = updated,
                completedAt = completed,
                groupName = "口播"
            ),
            ScriptEntity(
                id = 2,
                title = "未分组稿件",
                content = "第一段\n\n第二段",
                createdAt = created,
                updatedAt = updated,
                completedAt = 0L,
                groupName = ""
            )
        )

        val md = buildMarkdownBackup(scripts, "backup_test.md")
        val parsed = parseMarkdownBackup(md, "fallback")

        assertEquals(2, parsed.size)
        assertEquals("开场白", parsed[0].title)
        assertEquals("大家好，今天聊一个话题。", parsed[0].content)
        assertEquals("口播", parsed[0].group)
        assertEquals(created, parsed[0].createdAt)
        assertEquals(updated, parsed[0].updatedAt)
        assertEquals(completed, parsed[0].completedAt)

        assertEquals("未分组稿件", parsed[1].title)
        assertEquals("第一段\n\n第二段", parsed[1].content)
        assertEquals("", parsed[1].group)
        assertEquals(0L, parsed[1].completedAt)
    }

    @Test
    fun parseMarkdownBackup_singleScriptWithoutH3_usesFallbackTitle() {
        val raw = "---\nauthor: test\n---\n\n这是一篇普通 md 口播稿。"
        val parsed = parseMarkdownBackup(raw, "我的讲稿")
        assertEquals(1, parsed.size)
        assertEquals("我的讲稿", parsed[0].title)
        assertEquals("这是一篇普通 md 口播稿。", parsed[0].content)
        assertEquals("", parsed[0].group)
    }

    @Test
    fun parseMarkdownBackup_blankFile_returnsEmpty() {
        assertTrue(parseMarkdownBackup("   \n\n ", "empty").isEmpty())
    }
}
