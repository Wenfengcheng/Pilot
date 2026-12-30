package io.github.rinceyuan.pilot.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import io.github.rinceyuan.pilot.ui.chat.SessionQuickPhrases

/**
 * Lightweight on-demand AI refiner for per-session quick-reply chips.
 *
 * Uses Pilot's existing GitHub Copilot OAuth token against `api.githubcopilot.com/chat/completions`
 * with `gpt-4o-mini` (fast, 0x-multiplier model) to semantically deduplicate, fix minor typos
 * (e.g. "有没有最新的维度消息" / "还有新的未读消息吗" -> "查下最新未读消息"), and distill up to
 * [SessionQuickPhrases.MAX_LEARNED] crisp quick-reply buttons for the current session.
 *
 * Any failure (offline, 401/403, timeout, malformed output) silently returns `null` so the UI
 * seamlessly falls back to local near-duplicate clustering with zero latency or error noise.
 */
class QuickPhraseAiRefiner(
    private val http: OkHttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun refine(
        token: String,
        sessionTitle: String,
        recentUserMessages: List<String>,
        excludePhrases: Set<String>,
        maxCount: Int = SessionQuickPhrases.MAX_LEARNED
    ): List<String>? = withContext(Dispatchers.IO) {
        if (token.isBlank() || recentUserMessages.size < 2 || maxCount <= 0) return@withContext null
        val samples = recentUserMessages
            .map { it.replace('\r', ' ').replace('\n', ' ').trim().take(80) }
            .filter { it.length >= 2 }
            .takeLast(12)
        if (samples.size < 2) return@withContext null

        val excludeLine = excludePhrases.take(12).joinToString("、")
        val prompt = buildString {
            appendLine("You generate concise mobile quick-reply button labels for an AI coding/ops chat session.")
            if (sessionTitle.isNotBlank()) {
                appendLine("Session title: ${sessionTitle.take(60)}")
            }
            appendLine("Recent user messages in this session:")
            samples.forEachIndexed { idx, msg -> appendLine("${idx + 1}. $msg") }
            if (excludeLine.isNotBlank()) {
                appendLine("Do NOT repeat or paraphrase these existing buttons: $excludeLine")
            }
            appendLine(
                "Task: Merge semantically duplicate requests, fix obvious typos, and output at most $maxCount " +
                    "reusable quick-reply phrases (each <= 14 characters, same language as the user). " +
                    "Reply with ONLY a JSON string array, e.g. [\"查下最新未读消息\", \"什么情况\"]."
            )
        }

        val bodyJson = buildJsonObject {
            put("model", MODEL_ID)
            put("temperature", 0)
            put("max_tokens", 80)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt)
                })
            })
        }.toString()

        val req = Request.Builder()
            .url(ENDPOINT_URL)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .header("Copilot-Integration-Id", "copilot-developer-cli")
            .header("Editor-Version", "copilot-cli/1.0.129")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()

        runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body.string()
                val content = json.parseToJsonElement(raw).jsonObject["choices"]
                    ?.jsonArray?.firstOrNull()?.jsonObject?.get("message")
                    ?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                    ?: return@use null
                parseAiQuickPhrasesResponse(content, maxCount = maxCount, json = json)
            }
        }.getOrNull()
    }

    companion object {
        private const val ENDPOINT_URL = "https://api.githubcopilot.com/chat/completions"
        private const val MODEL_ID = "gpt-4o-mini"

        internal fun parseAiQuickPhrasesResponse(
            content: String,
            maxCount: Int = SessionQuickPhrases.MAX_LEARNED,
            json: Json = Json { ignoreUnknownKeys = true }
        ): List<String>? {
            val start = content.indexOf('[')
            val end = content.lastIndexOf(']')
            if (start < 0 || end <= start) return null
            val slice = content.substring(start, end + 1)
            val arr = runCatching { json.parseToJsonElement(slice) as? JsonArray }.getOrNull()
                ?: return null
            val cleaned = ArrayList<String>(maxCount)
            for (el in arr) {
                val text = (el as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (!SessionQuickPhrases.isCleanShortQuickPhrase(text)) continue
                if (cleaned.none { SessionQuickPhrases.areNearDuplicatePhrases(it, text) }) {
                    cleaned.add(text)
                    if (cleaned.size >= maxCount) break
                }
            }
            return cleaned.takeIf { it.isNotEmpty() }
        }
    }
}
