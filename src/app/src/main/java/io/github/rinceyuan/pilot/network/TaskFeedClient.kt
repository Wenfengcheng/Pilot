package io.github.rinceyuan.pilot.network

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import io.github.rinceyuan.pilot.data.TaskFeedChangeEvent
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Real-time Mission Control Task Feed WebSocket client (`GET /cmc_internal/api/agents/feed/connect`).
 * Emits [TaskFeedChangeEvent] whenever remote sessions or host states change so the Session List
 * stays live without manual pull-to-refresh.
 */
class TaskFeedClient(
    private val wsHttp: OkHttpClient,
    private val api: CmcApiClient,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val _events = MutableSharedFlow<TaskFeedChangeEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<TaskFeedChangeEvent> = _events.asSharedFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    @Volatile
    private var activeSocket: WebSocket? = null
    @Volatile
    private var manualReconnectRequested = false
    private var loopJob: Job? = null
    private var currentToken: String? = null

    fun start(scope: CoroutineScope, token: String) {
        if (currentToken == token && loopJob?.isActive == true) return
        stop()
        currentToken = token
        loopJob = scope.launch {
            var backoffMs = 3_000L
            while (isActive) {
                try {
                    val conn = api.connectTaskFeed(token)
                    val wsUrl = conn.url?.takeIf { it.isNotBlank() } ?: run {
                        val base = conn.wpsEndpoint?.takeIf { it.isNotBlank() }
                            ?: throw IllegalStateException("TaskFeed 未返回 WebSocket 地址")
                        val tok = conn.accessToken.orEmpty()
                        if (base.contains("access_token=") || tok.isBlank()) base
                        else {
                            val sep = if (base.contains("?")) "&" else "?"
                            "$base${sep}access_token=${URLEncoder.encode(tok, "UTF-8")}"
                        }
                    }
                    val refreshAfterMs = (conn.reconnectInMs ?: 420_000L).coerceIn(60_000L, 600_000L)
                    val startedAt = System.currentTimeMillis()
                    manualReconnectRequested = false
                    runSingleSocket(wsUrl, conn.subprotocol, refreshAfterMs)
                    val livedMs = System.currentTimeMillis() - startedAt
                    if (manualReconnectRequested || livedMs >= 5_000L) {
                        backoffMs = 3_000L
                    } else {
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.w("TaskFeed", "Feed connection error: ${t.message}")
                    _isConnected.value = false
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                }
            }
        }
    }

    private suspend fun runSingleSocket(wsUrl: String, subprotocol: String, refreshAfterMs: Long) {
        val request = Request.Builder()
            .url(wsUrl)
            .header("Sec-WebSocket-Protocol", subprotocol)
            .build()

        suspendCancellableCoroutine<Unit> { cont ->
            val done = AtomicBoolean(false)
            val refreshTimer = java.util.Timer("task-feed-refresh", true)
            fun finish() {
                if (done.compareAndSet(false, true)) {
                    refreshTimer.cancel()
                    _isConnected.value = false
                    if (cont.isActive) cont.resume(Unit)
                }
            }

            val ws = wsHttp.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    activeSocket = webSocket
                    _isConnected.value = true
                    Log.d("TaskFeed", "Connected to Mission Control TaskFeed")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    parseFeedFrame(text)?.let { ev -> _events.tryEmit(ev) }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (activeSocket === webSocket) activeSocket = null
                    finish()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (activeSocket === webSocket) activeSocket = null
                    Log.w("TaskFeed", "Feed socket failed: ${t.message}")
                    finish()
                }
            })
            activeSocket = ws

            // Schedule graceful refresh before JWT expiry
            refreshTimer.schedule(object : java.util.TimerTask() {
                override fun run() {
                    runCatching { ws.close(1000, "token refresh") }
                }
            }, refreshAfterMs)

            cont.invokeOnCancellation {
                done.set(true)
                refreshTimer.cancel()
                runCatching { ws.cancel() }
                if (activeSocket === ws) activeSocket = null
                _isConnected.value = false
            }
        }
    }

    /**
     * Forces an immediate socket recycle (e.g. after Wi-Fi <-> 5G handoff) so the loop reconnects
     * on the new default network without waiting for WebSocket close/ping timeout on a dead link.
     */
    fun reconnectNow() {
        val ws = activeSocket ?: return
        manualReconnectRequested = true
        activeSocket = null
        _isConnected.value = false
        runCatching { ws.cancel() }
    }

    internal fun parseFeedFrame(raw: String): TaskFeedChangeEvent? {
        val frame = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        if (frame["type"]?.jsonPrimitive?.contentOrNull != "message") return null
        val data = frame["data"] as? JsonObject ?: return null
        if (data["type"]?.jsonPrimitive?.contentOrNull != "task.changed") return null
        val task = data["task"] as? JsonObject ?: return null
        val taskId = task["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val envObj = task["environment"] as? JsonObject
        return TaskFeedChangeEvent(
            taskId = taskId,
            state = task["state"]?.jsonPrimitive?.contentOrNull,
            updatedAt = task["updated_at"]?.jsonPrimitive?.contentOrNull,
            archivedAt = task["archived_at"]?.jsonPrimitive?.contentOrNull,
            latestSessionId = task["latest_session_id"]?.jsonPrimitive?.contentOrNull,
            environmentId = envObj?.get("id")?.jsonPrimitive?.contentOrNull
        )
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        currentToken = null
        runCatching { activeSocket?.close(1000, "stop") }
        activeSocket = null
        _isConnected.value = false
    }
}
