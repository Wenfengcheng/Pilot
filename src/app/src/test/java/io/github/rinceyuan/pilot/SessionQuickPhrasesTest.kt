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
    fun resolve_putsChosenPhrasesFirstThenAtMostTwoLearnedThenHints() {
        val turns = listOf(
            turn("1", "查下最新 Teams 消息"),
            turn("2", "什么情况"),
            turn("3", "这是一段超长的日志内容 https://example.com/1234567890"),
            turn("4", "什么情况"),
            turn("5", "查下最新 Teams 消息"),
            turn("6", "什么情况"),
            turn("7", "帮我汇总未读邮件"),
            turn("8", "继续")
        )

        val resolved = SessionQuickPhrases.resolve(
            turns = turns,
            globalPhrases = listOf("确认", "暂停", "继续"),
            sessionPinnedPhrases = listOf("看下发布状态"),
            hasChangesets = true
        )

        assertEquals(
            listOf("看下发布状态", "确认", "暂停", "继续", "什么情况", "查下最新 Teams 消息", "跑下测试", "看下 diff"),
            resolved.map { it.text }
        )
        assertEquals(QuickPhraseSource.SESSION_PINNED, resolved[0].source)
        assertEquals(QuickPhraseSource.GLOBAL, resolved[1].source)
        assertEquals(QuickPhraseSource.AUTO_LEARNED, resolved[4].source)
        assertEquals(QuickPhraseSource.CONTEXT_HINT, resolved[6].source)
    }

    @Test
    fun resolve_skipsLearnedPhrasesTheUserRemoved() {
        val turns = listOf(turn("1", "再看下"), turn("2", "adb看看"), turn("3", "再看下"), turn("4", "下载到NAS"))
        val resolved = SessionQuickPhrases.resolve(turns = turns, globalPhrases = emptyList(), hiddenLearned = setOf("再看下"))
        assertEquals(listOf("下载到NAS", "adb看看"), resolved.map { it.text })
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
