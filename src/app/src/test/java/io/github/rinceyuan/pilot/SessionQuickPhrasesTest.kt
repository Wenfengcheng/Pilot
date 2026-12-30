package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.data.ChatTurn
import io.github.rinceyuan.pilot.ui.chat.QuickPhraseSource
import io.github.rinceyuan.pilot.ui.chat.SessionQuickPhrases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionQuickPhrasesTest {

    private fun turn(id: String, text: String) = ChatTurn(id = id, userText = text)

    @Test
    fun isCleanShortQuickPhrase_filtersLongUrlsPathsAndCode() {
        assertTrue(SessionQuickPhrases.isCleanShortQuickPhrase("什么情况"))
        assertTrue(SessionQuickPhrases.isCleanShortQuickPhrase("查下最新 Teams 消息"))
        assertFalse(SessionQuickPhrases.isCleanShortQuickPhrase("a"))
        assertFalse(SessionQuickPhrases.isCleanShortQuickPhrase("这是一段非常非常长超过二十四个字的需求描述不应该变成快捷按钮"))
        assertFalse(SessionQuickPhrases.isCleanShortQuickPhrase("line1\nline2"))
        assertFalse(SessionQuickPhrases.isCleanShortQuickPhrase("https://github.com/a/b"))
        assertFalse(SessionQuickPhrases.isCleanShortQuickPhrase("C:\\Users\\a\\foo.log"))
        assertFalse(SessionQuickPhrases.isCleanShortQuickPhrase("看下 MainViewModel.kt"))
        assertFalse(SessionQuickPhrases.isCleanShortQuickPhrase("```kotlin"))
    }

    @Test
    fun resolve_promotesPinnedThenRepeatedAutoLearnedThenContextThenGlobal() {
        val turns = listOf(
            turn("1", "查下最新 Teams 消息"),
            turn("2", "什么情况"),
            turn("3", "这是一段超长的日志内容 https://example.com/1234567890"),
            turn("4", "什么情况"),
            turn("5", "查下最新 Teams 消息"),
            turn("6", "什么情况"),
            turn("7", "帮我汇总未读邮件")
        )

        val resolved = SessionQuickPhrases.resolve(
            turns = turns,
            globalPhrases = listOf("确认", "暂停", "继续", "排查下有没有bug"),
            sessionPinnedPhrases = listOf("看下发布状态"),
            hasChangesets = true,
            maxCount = 8
        )

        assertEquals("看下发布状态", resolved[0].text)
        assertEquals(QuickPhraseSource.SESSION_PINNED, resolved[0].source)

        // "什么情况" (count=3) ranked ahead of "查下最新 Teams 消息" (count=2)
        assertEquals("什么情况", resolved[1].text)
        assertEquals(QuickPhraseSource.AUTO_LEARNED, resolved[1].source)
        assertEquals("查下最新 Teams 消息", resolved[2].text)
        assertEquals(QuickPhraseSource.AUTO_LEARNED, resolved[2].source)

        // Recent single-use clean short prompt supplements when < 3 repeated prompts
        assertEquals("帮我汇总未读邮件", resolved[3].text)
        assertEquals(QuickPhraseSource.AUTO_LEARNED, resolved[3].source)

        // Context hints when hasChangesets = true
        assertTrue(resolved.any { it.text == "跑下测试" && it.source == QuickPhraseSource.CONTEXT_HINT })
        assertTrue(resolved.any { it.text == "看下 diff" && it.source == QuickPhraseSource.CONTEXT_HINT })

        // Global fallback fills remaining slots up to maxCount = 8
        assertEquals(8, resolved.size)
        assertTrue(resolved.any { it.text == "确认" && it.source == QuickPhraseSource.GLOBAL })
    }

    @Test
    fun resolve_deduplicatesCaseInsensitivelyAcrossLayers() {
        val turns = listOf(turn("1", "继续"), turn("2", "继续"))
        val resolved = SessionQuickPhrases.resolve(
            turns = turns,
            globalPhrases = listOf("继续", "确认"),
            sessionPinnedPhrases = listOf("继续")
        )
        assertEquals(1, resolved.count { it.text == "继续" })
        assertEquals(QuickPhraseSource.SESSION_PINNED, resolved.first { it.text == "继续" }.source)
    }
}
