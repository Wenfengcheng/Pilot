package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.ui.chat.DefaultSlashCommands
import io.github.rinceyuan.pilot.ui.chat.filterSlashCommands
import io.github.rinceyuan.pilot.ui.chat.mergeVoiceTranscript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlashCommandsAndVoiceTest {

    @Test
    fun filterSlashCommands_matchesOnlyLeadingSlashTokenWithoutSpaces() {
        assertTrue(filterSlashCommands("").isEmpty())
        assertTrue(filterSlashCommands("hello /plan").isEmpty())
        assertTrue(filterSlashCommands("/plan already typed").isEmpty())
        assertTrue(filterSlashCommands("/plan\nnext").isEmpty())

        assertEquals(DefaultSlashCommands.size, filterSlashCommands("/").size)

        val testMatches = filterSlashCommands("/te")
        assertTrue(testMatches.any { it.command == "/test" })

        val zhMatches = filterSlashCommands("/审查")
        assertTrue(zhMatches.any { it.command == "/review" })
    }

    @Test
    fun mergeVoiceTranscript_handlesEmptyChineseAndEnglishSpacing() {
        assertEquals("运行单元测试", mergeVoiceTranscript("", "运行单元测试"))
        assertEquals("先看日志再修复", mergeVoiceTranscript("先看日志", "再修复"))
        assertEquals("run unit tests", mergeVoiceTranscript("run", "unit tests"))
        assertEquals("already typed", mergeVoiceTranscript("already typed", "   "))
    }
}
