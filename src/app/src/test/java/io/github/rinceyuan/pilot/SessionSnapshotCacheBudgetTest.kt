package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.data.ChatPart
import io.github.rinceyuan.pilot.data.ChatTurn
import io.github.rinceyuan.pilot.network.CachedSessionSnapshot
import io.github.rinceyuan.pilot.network.enforceSnapshotCacheByteBudget
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionSnapshotCacheBudgetTest {

    private fun snapshot(uri: String, outputChars: Int) = CachedSessionSnapshot(
        sessionUri = uri,
        chatUri = null,
        envId = null,
        environmentName = "",
        sessionTitle = uri,
        workingDirectory = "",
        turns = listOf(
            ChatTurn(
                id = "t-$uri",
                parts = listOf(ChatPart.ToolCall(id = "c", toolName = "view", displayName = "view", output = "x".repeat(outputChars)))
            )
        ),
        turnsNextCursor = null,
        pendingMessages = emptyList(),
        selectedModelId = null,
        selectedReasoningEffort = null,
        selectedContextTier = null,
        selectedProviderId = null,
        sessionMode = "",
        approvalMode = "",
        effectiveApprovalMode = "",
        usageInfo = null,
        autoModeResolution = null,
        checkpoints = emptyList(),
        githubReferences = emptyList(),
        changes = null,
        changesets = emptyList(),
        mcpServers = emptyList(),
        isOversizedWithoutHistory = false
    )

    private fun lruCache() = LinkedHashMap<String, CachedSessionSnapshot>(16, 0.75f, true)

    @Test
    fun evictsLeastRecentlyUsedUntilWithinBudget() {
        val cache = lruCache()
        cache["a"] = snapshot("a", 1_000) // ~2KB each
        cache["b"] = snapshot("b", 1_000)
        cache["c"] = snapshot("c", 1_000)
        cache["a"] // touch: "b" becomes least recently used

        enforceSnapshotCacheByteBudget(cache, maxBytes = 4_100)

        assertEquals(listOf("c", "a"), cache.keys.toList())
    }

    @Test
    fun keepsMostRecentEntryEvenWhenItAloneExceedsBudget() {
        val cache = lruCache()
        cache["old"] = snapshot("old", 100)
        cache["huge"] = snapshot("huge", 50_000)

        enforceSnapshotCacheByteBudget(cache, maxBytes = 1_000)

        assertEquals(listOf("huge"), cache.keys.toList())
    }
}
