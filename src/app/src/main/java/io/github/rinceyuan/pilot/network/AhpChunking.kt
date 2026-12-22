package io.github.rinceyuan.pilot.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID


/**
 * Encodes outbound JSON-RPC payloads into AWPS `ChunkEnvelope` objects:
 * - Single `{"kind":"message","data":<payload>}` when UTF-8 size <= 921,600 bytes (900 KiB).
 * - Multi-part `{"kind":"chunk","group_id":...,"seq":i,"total":n,"bytes":base64}` when larger,
 *   up to 32 MiB / 4096 chunks, preventing AWPS 1 MiB WebSocket frame rejections on large images/plans.
 */
object ChunkEncoder {
    const val MAX_MESSAGE_BYTES = 33_554_432 // 32 MiB
    const val MAX_ENVELOPE_BYTES = 921_600   // 900 KiB (safe margin below AWPS 1 MiB frame cap)
    const val MAX_CHUNKS = 4096

    fun encode(
        payload: JsonElement,
        maxEnvelopeBytes: Int = MAX_ENVELOPE_BYTES
    ): List<JsonObject> {
        val payloadBytes = payload.toString().toByteArray(Charsets.UTF_8)
        require(payloadBytes.size <= MAX_MESSAGE_BYTES) {
            "消息体积 (${payloadBytes.size} bytes) 超出 32 MiB 上限"
        }

        val single = buildJsonObject {
            put("kind", "message")
            put("data", payload)
        }
        if (single.toString().toByteArray(Charsets.UTF_8).size <= maxEnvelopeBytes) {
            return listOf(single)
        }

        val groupId = UUID.randomUUID().toString()
        val overheadSample = buildJsonObject {
            put("kind", "chunk")
            put("group_id", groupId)
            put("seq", MAX_CHUNKS - 1)
            put("total", MAX_CHUNKS)
            put("bytes", "")
        }.toString().toByteArray(Charsets.UTF_8).size

        val rawBytesPerChunk = ((maxEnvelopeBytes - overheadSample) / 4) * 3
        require(rawBytesPerChunk > 0) {
            "分片阈值 ($maxEnvelopeBytes) 过小，无法容纳分片信封开销 ($overheadSample)"
        }

        val totalChunks = (payloadBytes.size + rawBytesPerChunk - 1) / rawBytesPerChunk
        require(totalChunks <= MAX_CHUNKS) {
            "消息分片数 ($totalChunks) 超出最大限制 ($MAX_CHUNKS)"
        }

        val encoder = Base64.getEncoder()
        return List(totalChunks) { seq ->
            val start = seq * rawBytesPerChunk
            val end = minOf(start + rawBytesPerChunk, payloadBytes.size)
            val sliceB64 = encoder.encodeToString(payloadBytes.copyOfRange(start, end))
            buildJsonObject {
                put("kind", "chunk")
                put("group_id", groupId)
                put("seq", seq)
                put("total", totalChunks)
                put("bytes", sliceB64)
            }
        }
    }
}

/**
 * Reassembles AWPS `kind: "chunk"` envelopes (`generation`, `group_id`, `seq`, `total`, Base64 `bytes`).
 */
class ChunkReassembler(private val json: Json = Json { ignoreUnknownKeys = true }) {
    private val buffers = LinkedHashMap<String, Array<ByteArray?>>()
    private val maxBufferedGroups = 64

    @Synchronized
    fun acceptChunk(envelope: JsonObject): JsonElement? {
        val groupId = envelope["group_id"]?.jsonPrimitive?.contentOrNull
            ?: envelope["id"]?.jsonPrimitive?.contentOrNull
            ?: return null
        val generation = envelope["generation"]?.jsonPrimitive?.contentOrNull ?: "0"
        val seq = envelope["seq"]?.jsonPrimitive?.intOrNull
            ?: envelope["index"]?.jsonPrimitive?.intOrNull
            ?: return null
        val total = envelope["total"]?.jsonPrimitive?.intOrNull ?: return null
        if (total <= 0 || total > 8192 || seq !in 0 until total) return null

        val bytesB64 = envelope["bytes"]?.jsonPrimitive?.contentOrNull ?: return null
        val decoded = runCatching { Base64.getDecoder().decode(bytesB64) }.getOrNull() ?: return null

        val key = "$generation:$groupId"
        if (!buffers.containsKey(key) && buffers.size >= maxBufferedGroups) {
            val oldest = buffers.keys.firstOrNull()
            if (oldest != null) buffers.remove(oldest)
        }
        val arr = buffers.getOrPut(key) { arrayOfNulls(total) }
        if (arr.size != total) {
            buffers.remove(key)
            return null
        }
        arr[seq] = decoded

        if (arr.all { it != null }) {
            buffers.remove(key)
            val baos = ByteArrayOutputStream()
            for (part in arr) {
                baos.write(part!!)
            }
            val fullText = baos.toString(Charsets.UTF_8.name())
            return runCatching { json.parseToJsonElement(fullText) }.getOrNull()
        }
        return null
    }

    @Synchronized
    fun clear() {
        buffers.clear()
    }
}

