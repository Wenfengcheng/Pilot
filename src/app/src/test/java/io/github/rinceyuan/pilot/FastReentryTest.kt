package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.data.ChatTurn
import io.github.rinceyuan.pilot.network.CachedSessionSnapshot
import io.github.rinceyuan.pilot.network.extendsReplayableSnapshot
import io.github.rinceyuan.pilot.network.shouldAttemptFastResume
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FastReentryTest {

    private fun sampleSnapshot(
        envId: String? = "env-1",
        chatUri: String? = "ahp-chat:/c1",
        turns: List<ChatTurn> = listOf(ChatTurn(id = "t1", startedAt = "", userText = "hi")),
        isOversizedWithoutHistory: Boolean = false,
        lastServerSeq: Long = 42L
    ) = CachedSessionSnapshot(
        sessionUri = "ahp-session:/s1",
        chatUri = chatUri,
        envId = envId,
        environmentName = "DevBox",
        sessionTitle = "Test",
        workingDirectory = "C:\\work",
        turns = turns,
        turnsNextCursor = null,
        pendingMessages = emptyList(),
        selectedModelId = null,
        selectedReasoningEffort = null,
        selectedContextTier = null,
        selectedProviderId = null,
        sessionMode = "interactive",
        approvalMode = "ask",
        effectiveApprovalMode = "ask",
        usageInfo = null,
        autoModeResolution = null,
        checkpoints = emptyList(),
        githubReferences = emptyList(),
        changes = null,
        changesets = emptyList(),
        mcpServers = emptyList(),
        isOversizedWithoutHistory = isOversizedWithoutHistory,
        lastServerSeq = lastServerSeq
    )

    @Test
    fun canIncrementalReplayFor_requiresMatchingEnvSeqChatUriAndNonEmptyTurns() {
        assertTrue(sampleSnapshot().canIncrementalReplayFor("env-1"))
        assertFalse(sampleSnapshot().canIncrementalReplayFor("env-2"))
        assertFalse(sampleSnapshot(chatUri = null).canIncrementalReplayFor("env-1"))
        assertFalse(sampleSnapshot(turns = emptyList()).canIncrementalReplayFor("env-1"))
        assertFalse(sampleSnapshot(lastServerSeq = 0L).canIncrementalReplayFor("env-1"))
        assertFalse(sampleSnapshot(isOversizedWithoutHistory = true).canIncrementalReplayFor("env-1"))
    }

    @Test
    fun extendsReplayableSnapshot_onlyWhenTheTurnsReachBackToTheCachedOnes() {
        val cached = sampleSnapshot(turns = listOf(ChatTurn(id = "t1"), ChatTurn(id = "t2")))
        // Cached turns plus a replayed one: the seq may advance while the older history still downloads.
        assertTrue(extendsReplayableSnapshot(listOf(ChatTurn(id = "t1"), ChatTurn(id = "t2"), ChatTurn(id = "t3")), cached))
        // A live-only transcript that starts after the cached turns is partial.
        assertFalse(extendsReplayableSnapshot(listOf(ChatTurn(id = "t3")), cached))
        assertFalse(extendsReplayableSnapshot(listOf(ChatTurn(id = "t1")), sampleSnapshot(lastServerSeq = 0L)))
        assertFalse(extendsReplayableSnapshot(listOf(ChatTurn(id = "t1")), null))
    }

    @Test
    fun shouldAttemptFastResume_enablesOnNormalReentryWhenSocketDropped_andSkipsOnReloadFullHistory() {
        assertTrue(
            shouldAttemptFastResume(
                forceReconnect = false,
                hasLiveSocket = false,
                reloadFullHistory = false,
                hasMatchingTarget = true
            )
        )
        assertTrue(
            shouldAttemptFastResume(
                forceReconnect = true,
                hasLiveSocket = true,
                reloadFullHistory = false,
                hasMatchingTarget = true
            )
        )
        assertFalse(
            shouldAttemptFastResume(
                forceReconnect = false,
                hasLiveSocket = true,
                reloadFullHistory = false,
                hasMatchingTarget = true
            )
        )
        assertFalse(
            shouldAttemptFastResume(
                forceReconnect = true,
                hasLiveSocket = false,
                reloadFullHistory = true,
                hasMatchingTarget = true
            )
        )
        assertFalse(
            shouldAttemptFastResume(
                forceReconnect = false,
                hasLiveSocket = false,
                reloadFullHistory = false,
                hasMatchingTarget = false
            )
        )
    }
}
