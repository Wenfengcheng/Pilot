package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.data.EnvironmentInfo
import io.github.rinceyuan.pilot.network.CmcApiClient
import io.github.rinceyuan.pilot.network.CmcAuthException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class CmcApiClientEnvironmentTest {
    private val requests = CopyOnWriteArrayList<Request>()
    @Volatile private var deleteCode = 204
    @Volatile private var listedStatus = "offline"

    private val api = CmcApiClient(
        OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            requests += req
            val (code, body) = if (req.method == "DELETE") {
                deleteCode to ""
            } else {
                200 to """[{"id":"gone","kind":"user-local","status":"$listedStatus","name":"Copilot CLI on mbp"},""" +
                    """{"id":"kept","kind":"user-local","status":"online","name":"Copilot CLI on BZA"}]"""
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
    )

    @Test
    fun deleteEnvironment_sendsDeleteAndHidesTheHostFromALaterList() = runBlocking {
        api.deleteEnvironment("tok", "gone")
        val req = requests.single()
        assertEquals("DELETE", req.method)
        assertEquals("/cmc_internal/api/agents/environments/gone", req.url.encodedPath)
        assertEquals("Bearer tok", req.header("Authorization"))
        // A list requested before the removal may still carry it.
        assertEquals(listOf("kept"), api.listEnvironments("tok").map { it.id })
        // Unless it is back online (re-registered).
        listedStatus = "online"
        assertEquals(listOf("gone", "kept"), api.listEnvironments("tok").map { it.id })
    }

    @Test
    fun deleteEnvironment_alreadyGoneCountsAsRemoved() = runBlocking {
        deleteCode = 404
        api.deleteEnvironment("tok", "gone")
        assertEquals(listOf("kept"), api.listEnvironments("tok").map { it.id })
    }

    @Test
    fun deleteEnvironment_refusedIsReportedAndKeepsTheHost() = runBlocking {
        deleteCode = 403
        try {
            api.deleteEnvironment("tok", "gone")
            fail("expected a refusal")
        } catch (e: CmcAuthException) {
            assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("权限不足"))
        }
        assertEquals(listOf("gone", "kept"), api.listEnvironments("tok").map { it.id })
    }

    @Test
    fun recentlyRemovedHosts_reappearAfterTheHideWindow() {
        val removed = mutableMapOf("gone" to 0L)
        val envs = listOf(EnvironmentInfo(id = "gone", status = "offline"))
        assertEquals(emptyList<EnvironmentInfo>(), CmcApiClient.withoutRecentlyRemoved(envs, removed, 1_000L))
        val later = CmcApiClient.REMOVED_ENVIRONMENT_HIDE_MS + 1
        assertEquals(envs, CmcApiClient.withoutRecentlyRemoved(envs, removed, later))
        assertTrue("expired entry dropped", removed.isEmpty())
    }
}
