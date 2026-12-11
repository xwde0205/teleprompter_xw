package com.example.teleprompter_xw

import com.example.teleprompter_xw.ui.deriveScriptTitle
import com.example.teleprompter_xw.ui.normalizeScriptForDedup
import org.junit.Assert.assertEquals
import org.junit.Test

class ScriptHelpersTest {

    @Test
    fun deriveScriptTitle_picksFirstNonBlankLineAndCapsAt20Chars() {
        val content = "\n   \n   这是一段超过二十个字符的口播稿第一行内容测试   \n第二行"
        assertEquals("这是一段超过二十个字符的口播稿第一行内容", deriveScriptTitle(content, "无标题"))
    }

    @Test
    fun deriveScriptTitle_returnsFallbackWhenBlank() {
        assertEquals("Untitled", deriveScriptTitle("   \n\t  ", "Untitled"))
    }

    @Test
    fun normalizeScriptForDedup_stripsAllWhitespace() {
        assertEquals(
            "HelloWorld你好",
            normalizeScriptForDedup("  Hello \n\t World \u3000 你好 ")
        )
    }
}
