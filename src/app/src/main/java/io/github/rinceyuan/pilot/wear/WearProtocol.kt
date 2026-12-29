package io.github.rinceyuan.pilot.wear

import io.github.rinceyuan.pilot.data.ChatPart
import io.github.rinceyuan.pilot.data.ChatTurn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Messages between Pilot and its band app (wear/miband8pro), carried as UTF-8 JSON by the Xiaomi wearable SDK
 * (phone) and `@system.interconnect` (band). Every message has `t` (type) and `v` (protocol version). Bluetooth
 * carries about 1-2 KB per message comfortably, so texts are clipped and lists kept short.
 */
object WearProtocol {
    const val VERSION = 1
    const val MAX_LIST_ITEMS = 8
    const val MAX_TITLE_CHARS = 40
    const val MAX_SNIPPET_CHARS = 240
    const val MAX_PHRASES = 4
    const val MAX_PHRASE_CHARS = 16
    const val MAX_SEND_CHARS = 500
    /** One page of the full last reply (about 900 bytes of CJK text). */
    const val PAGE_CHARS = 300

    /** Attention, most urgent first; the band sorts and colours by it. */
    const val ATTN_APPROVAL = "approval"
    const val ATTN_INPUT = "input"
    const val ATTN_DONE = "done"

    private val json = Json { ignoreUnknownKeys = true }

    sealed interface Incoming {
        /**
         * The band app opened (or came back to its list). [info]: its own diagnostics (page, module, listeners,
         * messages received), only logged.
         */
        data class Hello(val version: String?, val info: String? = null) : Incoming
        data object ListRequest : Incoming
        /** The band app is still open (keeps updates coming); nothing else to do. */
        data object Ping : Incoming
        data class Open(val sid: String) : Incoming
        data class Send(val sid: String, val text: String, val rid: String) : Incoming
        data class Approve(val sid: String, val allow: Boolean, val rid: String) : Incoming
        data class Stop(val sid: String, val rid: String) : Incoming
        /** Page [page] (0-based) of the session's full last reply. */
        data class ReplyPage(val sid: String, val page: Int) : Incoming
        /** A debug line from the band app (received data, JS errors), written to the diagnostics log. */
        data class Debug(val text: String) : Incoming
    }

    data class ListItem(
        val sid: String,
        val title: String,
        val host: String?,
        val running: Boolean,
        val attention: String?,
        val updatedMinutesAgo: Long?,
        val pinned: Boolean = false,
        /** Not drivable now (host offline or session closed); listed only because it is pinned. */
        val offline: Boolean = false
    )

    data class Detail(
        val sid: String,
        val title: String,
        val host: String?,
        /** Connected to this session right now: actions go through at once. */
        val live: Boolean,
        val connecting: Boolean,
        val running: Boolean,
        val attention: String?,
        val snippet: String,
        val approvalTool: String?,
        /** A question Copilot is waiting on; [phrases] are then its choices when the band can answer it. */
        val question: String? = null,
        val phrases: List<String>,
        /** Why actions are unavailable, shown instead of them (e.g. the phone shows another chat). */
        val blockedReason: String?,
        /** The last reply is longer than [snippet]: the band can page through it (ReplyPage). */
        val more: Boolean = false
    )

    /**
     * Decodes what the band sent. The interconnect layer delivers `send({ data })` either as that object's JSON or
     * wrapped in `{"data": ...}` (possibly as a JSON string), so all three are accepted. Null for anything else.
     */
    fun parse(bytes: ByteArray): Incoming? {
        var element: JsonElement = runCatching { json.parseToJsonElement(bytes.decodeToString()) }.getOrNull() ?: return null
        repeat(2) {
            val obj = element as? JsonObject
            if (obj != null && obj["t"] == null && obj["data"] != null) element = obj["data"]!!
            val prim = element as? JsonPrimitive
            if (prim != null && prim.isString) {
                element = runCatching { json.parseToJsonElement(prim.content) }.getOrNull() ?: return null
            }
        }
        val obj = element as? JsonObject ?: return null
        fun str(key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val sid = str("sid")
        val rid = str("rid")
        return when (str("t")) {
            "hello" -> Incoming.Hello(str("ver").take(20).ifEmpty { null }, str("i").take(80).ifEmpty { null })
            "list" -> Incoming.ListRequest
            "ping" -> Incoming.Ping
            "open" -> sid.takeIf { it.isNotEmpty() }?.let { Incoming.Open(it) }
            "send" -> {
                val text = str("text").take(MAX_SEND_CHARS)
                if (sid.isEmpty() || text.isEmpty()) null else Incoming.Send(sid, text, rid)
            }
            "approve" -> {
                val allow = (obj["allow"] as? JsonPrimitive)?.booleanOrNull ?: return null
                if (sid.isEmpty()) null else Incoming.Approve(sid, allow, rid)
            }
            "stop" -> if (sid.isEmpty()) null else Incoming.Stop(sid, rid)
            "page" -> {
                val page = (obj["page"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
                if (sid.isEmpty()) null else Incoming.ReplyPage(sid, page.coerceAtLeast(0))
            }
            "dbg" -> Incoming.Debug(str("m").take(300))
            else -> null
        }
    }

    fun listMessage(items: List<ListItem>): ByteArray = frame {
        put("v", VERSION)
        put("t", "list")
        put("items", buildJsonArray {
            items.take(MAX_LIST_ITEMS).forEach { item ->
                add(buildJsonObject {
                    put("sid", item.sid)
                    put("title", clip(item.title, MAX_TITLE_CHARS))
                    item.host?.let { put("host", clip(it, 12)) }
                    put("run", item.running)
                    item.attention?.let { put("attn", it) }
                    item.updatedMinutesAgo?.let { put("ago", it) }
                    if (item.pinned) put("pin", true)
                    if (item.offline) put("off", true)
                })
            }
        })
    }

    fun detailMessage(d: Detail): ByteArray = frame {
        put("v", VERSION)
        put("t", "session")
        put("sid", d.sid)
        put("title", clip(d.title, MAX_TITLE_CHARS))
        d.host?.let { put("host", clip(it, 12)) }
        put("live", d.live)
        put("connecting", d.connecting)
        put("run", d.running)
        d.attention?.let { put("attn", it) }
        put("snippet", clip(d.snippet, MAX_SNIPPET_CHARS, keepEnd = true))
        d.approvalTool?.let { put("tool", clip(it, 24)) }
        d.question?.let { put("q", clip(it, 80)) }
        put("phrases", buildJsonArray {
            d.phrases.filter { it.isNotBlank() }.take(MAX_PHRASES).forEach { add(JsonPrimitive(clip(it, MAX_PHRASE_CHARS))) }
        })
        d.blockedReason?.let { put("blocked", it) }
        if (d.more) put("more", true)
    }

    /** The full last reply as plain text, split into pages of [PAGE_CHARS]. */
    fun replyPages(reply: String): List<String> {
        val plain = clip(reply, Int.MAX_VALUE)
        return if (plain.isEmpty()) emptyList() else plain.chunked(PAGE_CHARS)
    }

    fun pageMessage(sid: String, page: Int, pages: List<String>): ByteArray = frame {
        put("v", VERSION)
        put("t", "page")
        put("sid", sid)
        put("page", page)
        put("pages", pages.size)
        put("text", pages.getOrElse(page) { "" })
    }

    fun resultMessage(rid: String, ok: Boolean, message: String): ByteArray = frame {
        put("v", VERSION)
        put("t", "result")
        put("rid", rid)
        put("ok", ok)
        put("msg", clip(message, 40))
    }

    /**
     * Wraps a message as `{"data": {...}}`. The band's interconnect layer may hand the page either the whole payload
     * or only its `data` member (it wraps the band's own sends the same way), and bridge.js unwraps either form.
     */
    private fun frame(body: JsonObjectBuilder.() -> Unit): ByteArray =
        buildJsonObject { put("data", buildJsonObject(body)) }.toString().encodeToByteArray()

    /**
     * Collapses whitespace and Markdown markup for a small screen and limits it to [max] characters. A reply's end
     * carries its conclusion, so [keepEnd] keeps the tail instead of the start.
     */
    fun clip(text: String, max: Int, keepEnd: Boolean = false): String {
        val plain = text
            .replace(Regex("```[\\s\\S]*?```"), " [代码] ")
            .replace(Regex("[*_`#>|]+"), "")
            .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (plain.length <= max) return plain
        return if (keepEnd) "…" + plain.takeLast(max - 1).trimStart() else plain.take(max - 1).trimEnd() + "…"
    }

    /** The last thing the assistant said in [turns]: its latest reply text, else the latest user prompt. */
    fun lastReplyText(turns: List<ChatTurn>): String {
        for (turn in turns.asReversed()) {
            if (turn.isInternal) continue
            val reply = turn.parts.filterIsInstance<ChatPart.Markdown>().lastOrNull { it.content.isNotBlank() }
            if (reply != null) return reply.content
            if (turn.userText.isNotBlank()) return "你：" + turn.userText
        }
        return ""
    }
}
