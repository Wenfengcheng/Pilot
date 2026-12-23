package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.network.AhpSessionClient
import io.github.rinceyuan.pilot.network.CmcApiClient
import io.github.rinceyuan.pilot.network.FALLBACK_CHAT_MAX_TURNS
import io.github.rinceyuan.pilot.network.RelayClosedException
import io.github.rinceyuan.pilot.network.SubscribeFailureKind
import io.github.rinceyuan.pilot.network.buildChatSubscribeParams
import io.github.rinceyuan.pilot.network.classifySubscribeFailure
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LongContextAttachTest {

    @Test
    fun classifySubscribeFailure_distinguishesRelayDropTimeoutAndOther() {
        assertEquals(
            SubscribeFailureKind.RELAY_DROP,
            classifySubscribeFailure(RelayClosedException("relay closed"))
        )
        assertEquals(
            SubscribeFailureKind.RELAY_DROP,
            classifySubscribeFailure(IllegalStateException("宿主机主动断开连接"))
        )
        assertEquals(
            SubscribeFailureKind.TIMEOUT,
            classifySubscribeFailure(IllegalStateException("宿主机响应超时 (subscribe, 20s)"))
        )
        assertEquals(
            SubscribeFailureKind.TIMEOUT,
            classifySubscribeFailure(IllegalStateException("WebSocket 已关闭"))
        )
        assertEquals(
            SubscribeFailureKind.OTHER,
            classifySubscribeFailure(IllegalStateException("RPC -32001: session not found"))
        )
    }

    @Test
    fun slowSnapshotBypass_cachesInMemoryFirst_andPromotesToOversizedOnRepeatedTimeout() {
        val http = OkHttpClient()
        val client = AhpSessionClient(http, CmcApiClient(http))
        val detected = mutableListOf<String>()
        val cleared = mutableListOf<String>()
        client.onOversizedChatDetected = { detected.add(it) }
        client.onOversizedChatCleared = { cleared.add(it) }

        val chatUri = "ahp-chat:/heavy-session"
        assertFalse(client.shouldUseLightweightAttach(chatUri))

        // First timeout: cached in-memory only, not yet persisted as permanently oversized
        client.recordSlowSnapshotBypass(chatUri, definitiveRelayDrop = false)
        assertTrue(client.shouldUseLightweightAttach(chatUri))
        assertTrue(detected.isEmpty())

        // Second consecutive timeout: promoted to persistent oversizedChatUris
        client.recordSlowSnapshotBypass(chatUri, definitiveRelayDrop = false)
        assertTrue(client.shouldUseLightweightAttach(chatUri))
        assertEquals(listOf(chatUri), detected)

        // Successful normal subscribe (e.g. after /compact) clears both in-memory and persistent marks
        client.clearSnapshotBypassMarks(chatUri)
        assertFalse(client.shouldUseLightweightAttach(chatUri))
        assertEquals(listOf(chatUri), cleared)
    }

    @Test
    fun definitiveRelayDrop_promotesImmediatelyToOversized() {
        val http = OkHttpClient()
        val client = AhpSessionClient(http, CmcApiClient(http))
        val detected = mutableListOf<String>()
        client.onOversizedChatDetected = { detected.add(it) }

        val chatUri = "ahp-chat:/32mb-session"
        client.recordSlowSnapshotBypass(chatUri, definitiveRelayDrop = true)
        assertTrue(client.shouldUseLightweightAttach(chatUri))
        assertEquals(listOf(chatUri), detected)
    }

    @Test
    fun buildChatSubscribeParams_appliesCustomMaxTurns() {
        val http = OkHttpClient()
        val client = AhpSessionClient(http, CmcApiClient(http))
        val params = client.buildChatSubscribeParams("ahp-chat:/test", maxTurns = FALLBACK_CHAT_MAX_TURNS)
        val view = params["view"]!!.jsonObject
        assertEquals(FALLBACK_CHAT_MAX_TURNS, view["turns"]!!.jsonPrimitive.int)
    }
}
