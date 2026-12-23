package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.data.ChatTurn
import io.github.rinceyuan.pilot.data.ModelOption
import io.github.rinceyuan.pilot.data.SessionSummary
import io.github.rinceyuan.pilot.network.ActiveTasksSummary
import io.github.rinceyuan.pilot.network.AhpParser
import io.github.rinceyuan.pilot.network.reduceAction
import io.github.rinceyuan.pilot.network.resolveModelSelectionFromTurns
import io.github.rinceyuan.pilot.ui.filterRemovedOrArchivedSessions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextTierAndSessionFilterTest {

    @Test
    fun parseAvailableModelsAndTurnsPreserveLongContextTier() {
        val initJson = Json.parseToJsonElement(
            """
            {
              "snapshots": [
                {
                  "resource": "ahp-root://",
                  "state": {
                    "agents": [
                      {
                        "provider": "copilot",
                        "models": [
                          {
                            "id": "gemini-4-neon",
                            "name": "Gemini 4 Neon",
                            "maxContextWindow": 200000,
                            "configSchema": {
                              "properties": {
                                "reasoningEffort": { "enum": ["low", "medium", "high"] },
                                "contextTier": { "enum": ["default", "long_context"] }
                              }
                            }
                          }
                        ]
                      }
                    ]
                  }
                }
              ]
            }
            """.trimIndent()
        ).jsonObject

        val models = AhpParser.parseAvailableModels(initJson)
        assertEquals(1, models.size)
        assertEquals(listOf("default", "long_context"), models[0].contextTiers)

        val turnAction = Json.parseToJsonElement(
            """
            {
              "type": "chat/turnStarted",
              "turnId": "t1",
              "message": {
                "text": "hello",
                "model": {
                  "id": "gemini-4-neon",
                  "config": {
                    "reasoningEffort": "high",
                    "contextTier": "long_context",
                    "providerId": "copilot"
                  }
                }
              }
            }
            """.trimIndent()
        ).jsonObject

        val turns = AhpParser.reduceAction(emptyList(), turnAction)
        assertEquals(1, turns.size)
        assertEquals("long_context", turns[0].modelContextTier)
        assertEquals("copilot", turns[0].modelProviderId)

        val resolved = resolveModelSelectionFromTurns(
            turns = turns,
            availableModels = models,
            fallbackModelId = null,
            fallbackEffort = null,
            fallbackContextTier = null,
            fallbackProviderId = null
        )
        assertEquals("gemini-4-neon", resolved.modelId)
        assertEquals("high", resolved.reasoningEffort)
        assertEquals("long_context", resolved.contextTier)
        assertEquals("copilot", resolved.providerId)
    }

    @Test
    fun resolveModelSelectionDropsUnsupportedContextTierForTargetModel() {
        val models = listOf(
            ModelOption(
                id = "small-model",
                name = "Small",
                reasoningEfforts = listOf("low"),
                contextTiers = listOf("default")
            )
        )
        val turns = listOf(
            ChatTurn(
                id = "t1",
                modelId = "small-model",
                modelReasoningEffort = "high",
                modelContextTier = "long_context",
                modelProviderId = "copilot"
            )
        )
        val resolved = resolveModelSelectionFromTurns(
            turns = turns,
            availableModels = models,
            fallbackModelId = null,
            fallbackEffort = null,
            fallbackContextTier = null,
            fallbackProviderId = null
        )
        assertEquals("small-model", resolved.modelId)
        assertNull(resolved.reasoningEffort)
        assertNull(resolved.contextTier)
    }

    @Test
    fun filterRemovedOrArchivedSessionsDropsDeletedAndArchivedHistory() {
        val keptLive = SessionSummary(
            id = "s-live",
            name = "Active",
            state = "in_progress",
            taskId = "t-live",
            environmentId = "env-1",
            ahpResourceUri = "ahp-session:/s-live",
            lastUpdatedAt = "2026-12-23T01:00:00Z"
        )
        val archivedHistory = SessionSummary(
            id = "s-archived",
            name = "Archived",
            state = "cancelled",
            taskId = "t-archived",
            lastUpdatedAt = "2026-12-22T14:00:00Z"
        )
        val locallyDeleted = SessionSummary(
            id = "s-deleted",
            name = "Deleted",
            state = "completed",
            taskId = "t-deleted",
            lastUpdatedAt = "2026-12-20T01:00:00Z"
        )
        val keptHistory = SessionSummary(
            id = "s-kept",
            name = "Kept",
            state = "completed",
            taskId = "t-kept",
            lastUpdatedAt = "2026-12-22T12:00:00Z"
        )
        val olderBeyondWindow = SessionSummary(
            id = "s-old",
            name = "Older",
            state = "completed",
            taskId = "t-old",
            lastUpdatedAt = "2026-12-01T00:00:00Z"
        )

        val activeTasks = ActiveTasksSummary(
            activeTaskIds = setOf("t-live", "t-kept"),
            isExhaustive = false,
            oldestUpdatedAt = "2026-12-10T00:00:00Z"
        )

        val filtered = filterRemovedOrArchivedSessions(
            sessions = listOf(keptLive, archivedHistory, locallyDeleted, keptHistory, olderBeyondWindow),
            activeTasks = activeTasks,
            localDeletedKeys = setOf("t-deleted"),
            onlineHostIds = setOf("env-1")
        )

        assertEquals(listOf("s-live", "s-kept", "s-old"), filtered.map { it.id })
        assertTrue(filtered.none { it.id == "s-archived" || it.id == "s-deleted" })
    }
}
