package io.github.rinceyuan.pilot.network

import io.github.rinceyuan.pilot.data.ActiveClientInfo
import io.github.rinceyuan.pilot.data.AutoModeResolution
import io.github.rinceyuan.pilot.data.AutoTierFailureNotice
import io.github.rinceyuan.pilot.data.AutopilotObjectiveInfo
import io.github.rinceyuan.pilot.data.BackgroundWorkItem
import io.github.rinceyuan.pilot.data.ChangesetContent
import io.github.rinceyuan.pilot.data.ChangesetDescriptor
import io.github.rinceyuan.pilot.data.ChangesetFileDiff
import io.github.rinceyuan.pilot.data.ChangesetOperationInfo
import io.github.rinceyuan.pilot.data.ChangesetViewerState
import io.github.rinceyuan.pilot.data.ChatCompletionItem
import io.github.rinceyuan.pilot.data.ChatInputOption
import io.github.rinceyuan.pilot.data.ChatInputQuestion
import io.github.rinceyuan.pilot.data.ChatInputRequest
import io.github.rinceyuan.pilot.data.ChatPart
import io.github.rinceyuan.pilot.data.ChatTurn
import io.github.rinceyuan.pilot.data.CheckpointSummary
import io.github.rinceyuan.pilot.data.CompactionStatus
import io.github.rinceyuan.pilot.data.ConnectionPhase
import io.github.rinceyuan.pilot.data.EnvironmentInfo
import io.github.rinceyuan.pilot.data.GitHubReferenceItem
import io.github.rinceyuan.pilot.data.McpServerInfo
import io.github.rinceyuan.pilot.data.ModelOption
import io.github.rinceyuan.pilot.data.PendingChatMessage
import io.github.rinceyuan.pilot.data.PlanTodoItem
import io.github.rinceyuan.pilot.data.RemoteProjectInfo
import io.github.rinceyuan.pilot.data.RemoteResourceEntry
import io.github.rinceyuan.pilot.data.SessionChangesSummary
import io.github.rinceyuan.pilot.data.SessionInputNeededAlert
import io.github.rinceyuan.pilot.data.SessionPlanState
import io.github.rinceyuan.pilot.data.SessionSummary
import io.github.rinceyuan.pilot.data.SessionUsageInfo
import io.github.rinceyuan.pilot.data.ToolCallStatus
import io.github.rinceyuan.pilot.data.ToolConfirmationOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID

// --- Changesets & Unified Diff ---

fun AhpParser.parseChangesetDescriptors(arr: JsonArray?): List<ChangesetDescriptor> {
    if (arr == null) return emptyList()
    return arr.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val uri = obj["uriTemplate"]?.jsonPrimitive?.contentOrNull
            ?: obj["uri"]?.jsonPrimitive?.contentOrNull
            ?: obj["resource"]?.jsonPrimitive?.contentOrNull
            ?: return@mapNotNull null
        val label = obj["label"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
            ?: obj["description"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
            ?: "会话变更"
        ChangesetDescriptor(
            label = label,
            uriTemplate = uri,
            description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            changeKind = obj["changeKind"]?.jsonPrimitive?.contentOrNull.orEmpty()
        )
    }
}

fun AhpParser.mergeChangesetDescriptors(
    primary: List<ChangesetDescriptor>,
    secondary: List<ChangesetDescriptor>
): List<ChangesetDescriptor> {
    if (primary.isEmpty()) return secondary
    if (secondary.isEmpty()) return primary
    val seen = LinkedHashMap<String, ChangesetDescriptor>()
    for (d in primary) seen[d.uriTemplate] = d
    for (d in secondary) seen[d.uriTemplate] = d
    return seen.values.toList()
}

fun AhpParser.parseChangesetSnapshot(
    uri: String,
    label: String,
    state: JsonObject
): ChangesetViewerState {
    val status = state["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val files = (state["files"] as? JsonArray)?.mapNotNull { el ->
        (el as? JsonObject)?.let(::parseChangesetFile)
    }.orEmpty()
    val ops = parseChangesetOperations(state["operations"] as? JsonArray)
    val errObj = state["error"] as? JsonObject
    val errMsg = if (status == "error") {
        errObj?.get("message")?.jsonPrimitive?.contentOrNull?.ifBlank { "变更集计算失败" } ?: "变更集计算失败"
    } else {
        null
    }
    return ChangesetViewerState(
        isLoading = status == "computing" && files.isEmpty(),
        loaded = true,
        uri = uri,
        label = label.ifBlank { "文件变更" },
        status = status,
        files = files,
        operations = ops,
        errorMessage = errMsg
    )
}

fun AhpParser.parseChangesetFile(obj: JsonObject): ChangesetFileDiff? {
    val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
    val edit = obj["edit"] as? JsonObject
    val beforeSide = edit?.get("before") as? JsonObject
    val afterSide = edit?.get("after") as? JsonObject
    val rawUri = afterSide?.get("uri")?.jsonPrimitive?.contentOrNull
        ?: beforeSide?.get("uri")?.jsonPrimitive?.contentOrNull
        ?: obj["path"]?.jsonPrimitive?.contentOrNull
        ?: obj["uri"]?.jsonPrimitive?.contentOrNull
        ?: id
    val cleanPath = rawUri
        .removePrefix("file:///")
        .removePrefix("file://")
        .let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
    val diffObj = edit?.get("diff") as? JsonObject
    val added = diffObj?.get("added")?.jsonPrimitive?.intOrNull ?: 0
    val removed = diffObj?.get("removed")?.jsonPrimitive?.intOrNull ?: 0
    val reviewed = obj["reviewed"]?.jsonPrimitive?.booleanOrNull ?: false
    return ChangesetFileDiff(
        id = id,
        path = cleanPath,
        beforeContent = beforeSide?.let { parseChangesetContent(it["content"]) },
        afterContent = afterSide?.let { parseChangesetContent(it["content"]) },
        additions = added,
        deletions = removed,
        reviewed = reviewed
    )
}

private fun parseChangesetContent(el: JsonElement?): ChangesetContent {
    if (el is JsonObject) {
        val uri = el["uri"]?.jsonPrimitive?.contentOrNull
        if (!uri.isNullOrBlank()) {
            return ChangesetContent.Reference(uri, el["nonce"]?.jsonPrimitive?.contentOrNull)
        }
        val text = el["text"]?.jsonPrimitive?.contentOrNull ?: el["data"]?.jsonPrimitive?.contentOrNull
        if (text != null) return ChangesetContent.Inline(text)
    }
    if (el is JsonPrimitive && el.isString) {
        val value = el.content
        return if (value.startsWith("ahp-") || value.startsWith("file://") || value.startsWith("copilot-")) {
            ChangesetContent.Reference(value)
        } else ChangesetContent.Inline(value)
    }
    return ChangesetContent.Unavailable
}

fun AhpParser.parseChangesetOperations(arr: JsonArray?): List<ChangesetOperationInfo> {
    if (arr == null) return emptyList()
    return arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val label = o["label"]?.jsonPrimitive?.contentOrNull?.ifBlank { id } ?: id
        val desc = o["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val status = o["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val destructive = o["destructive"]?.jsonPrimitive?.booleanOrNull
            ?: (o["confirmation"] != null && o["confirmation"] !is JsonNull)
            || id.contains("revert", ignoreCase = true)
            || id.contains("discard", ignoreCase = true)
        ChangesetOperationInfo(
            id = id,
            label = label,
            description = desc,
            status = status,
            destructive = destructive
        )
    }
}

fun AhpParser.reduceChangesetAction(
    current: ChangesetViewerState,
    action: JsonObject
): ChangesetViewerState {
    return when (action["type"]?.jsonPrimitive?.contentOrNull) {
        "changeset/contentChanged" -> {
            val prevById = current.files.associateBy { it.id }
            val files = (action["files"] as? JsonArray)?.mapNotNull { el ->
                (el as? JsonObject)?.let(::parseChangesetFile)?.let { parsed ->
                    val prev = prevById[parsed.id]
                    if (prev != null && prev.beforeContent == parsed.beforeContent && prev.afterContent == parsed.afterContent) {
                        parsed.copy(diff = prev.diff, diffError = prev.diffError)
                    } else {
                        parsed
                    }
                }
            }.orEmpty()
            val ops = if (action.containsKey("operations")) {
                parseChangesetOperations(action["operations"] as? JsonArray)
            } else {
                current.operations
            }
            current.copy(
                isLoading = false,
                loaded = true,
                files = files,
                operations = ops
            )
        }
        "changeset/cleared" -> {
            current.copy(
                isLoading = false,
                loaded = true,
                files = emptyList()
            )
        }
        "changeset/filesReviewChanged" -> {
            val ids = (action["files"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                ?.toSet()
                .orEmpty()
            val reviewed = action["reviewed"]?.jsonPrimitive?.booleanOrNull ?: return current
            if (ids.isEmpty()) return current
            current.copy(
                files = current.files.map { f -> if (f.id in ids) f.copy(reviewed = reviewed) else f }
            )
        }
        "changeset/fileSet" -> {
            val fileObj = (action["file"] as? JsonObject) ?: action
            val parsed = parseChangesetFile(fileObj) ?: return current
            val idx = current.files.indexOfFirst { it.id == parsed.id }
            val updated = if (idx >= 0) {
                val prev = current.files[idx]
                val unchanged = prev.beforeContent == parsed.beforeContent && prev.afterContent == parsed.afterContent
                current.files.toMutableList().also {
                    it[idx] = if (unchanged) parsed.copy(diff = prev.diff, diffError = prev.diffError) else parsed
                }
            } else {
                current.files + parsed
            }
            current.copy(isLoading = false, loaded = true, files = updated)
        }
        "changeset/fileRemoved" -> {
            val fileId = action["fileId"]?.jsonPrimitive?.contentOrNull
                ?: action["id"]?.jsonPrimitive?.contentOrNull
                ?: return current
            current.copy(files = current.files.filterNot { it.id == fileId })
        }
        "changeset/operationsChanged" -> {
            val ops = parseChangesetOperations(action["operations"] as? JsonArray)
            current.copy(operations = ops)
        }
        "changeset/operationStatusChanged" -> {
            val opId = action["operationId"]?.jsonPrimitive?.contentOrNull
                ?: action["id"]?.jsonPrimitive?.contentOrNull
                ?: return current
            val status = action["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val updated = current.operations.map { op ->
                if (op.id == opId) op.copy(status = status) else op
            }
            current.copy(operations = updated)
        }
        "changeset/statusChanged" -> {
            val status = action["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val errObj = action["error"] as? JsonObject
            val errMsg = if (status == "error") {
                errObj?.get("message")?.jsonPrimitive?.contentOrNull?.ifBlank { "变更集计算失败" } ?: "变更集计算失败"
            } else {
                null
            }
            current.copy(
                status = status,
                isLoading = status == "computing" && current.files.isEmpty(),
                errorMessage = errMsg
            )
        }
        else -> current
    }
}

/**
 * Generates a compact unified diff between [beforeText] and [afterText] for mobile diff viewing.
 * Falls back gracefully on very large files (> 600 lines) to avoid heavy O(N*M) DP on UI threads.
 */
fun AhpParser.computeSimpleUnifiedDiff(
    beforeText: String?,
    afterText: String?,
    path: String
): String {
    if (beforeText == null && afterText == null) return ""
    if (beforeText == null) {
        val lines = afterText.orEmpty().lines().take(250)
        return buildString {
            appendLine("--- /dev/null")
            appendLine("+++ b/$path")
            appendLine("@@ -0,0 +1,${lines.size} @@")
            lines.forEach { appendLine("+$it") }
        }.trimEnd()
    }
    if (afterText == null) {
        val lines = beforeText.lines().take(250)
        return buildString {
            appendLine("--- a/$path")
            appendLine("+++ /dev/null")
            appendLine("@@ -1,${lines.size} +0,0 @@")
            lines.forEach { appendLine("-$it") }
        }.trimEnd()
    }
    if (beforeText == afterText) return "(无内容差异)"

    val a = beforeText.lines()
    val b = afterText.lines()
    if (a.size.toLong() * b.size > 360_000) {
        // Fast trimmed prefix/suffix diff for very large files
        var start = 0
        while (start < a.size && start < b.size && a[start] == b[start]) start++
        var endA = a.lastIndex
        var endB = b.lastIndex
        while (endA >= start && endB >= start && a[endA] == b[endB]) {
            endA--
            endB--
        }
        return buildString {
            appendLine("--- a/$path")
            appendLine("+++ b/$path")
            appendLine("@@ -${start + 1},${(endA - start + 1).coerceAtLeast(0)} +${start + 1},${(endB - start + 1).coerceAtLeast(0)} @@")
            for (i in maxOf(0, start - 2) until start) appendLine(" ${a[i]}")
            for (i in start..minOf(endA, start + 120)) appendLine("-${a[i]}")
            for (i in start..minOf(endB, start + 120)) appendLine("+${b[i]}")
            for (i in (endB + 1)..minOf(b.lastIndex, endB + 2)) appendLine(" ${b[i]}")
        }.trimEnd()
    }

    val n = a.size
    val m = b.size
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
    }
    val ops = mutableListOf<Pair<Char, String>>()
    var i = 0
    var j = 0
    while (i < n && j < m) {
        when {
            a[i] == b[j] -> {
                ops.add(' ' to a[i])
                i++
                j++
            }
            dp[i + 1][j] >= dp[i][j + 1] -> {
                ops.add('-' to a[i])
                i++
            }
            else -> {
                ops.add('+' to b[j])
                j++
            }
        }
    }
    while (i < n) ops.add('-' to a[i++])
    while (j < m) ops.add('+' to b[j++])

    val changedIndices = ops.indices.filter { ops[it].first != ' ' }
    if (changedIndices.isEmpty()) return "(无内容差异)"

    val context = 3
    val sb = StringBuilder()
    sb.appendLine("--- a/$path")
    sb.appendLine("+++ b/$path")
    var idx = 0
    while (idx < changedIndices.size) {
        val hunkStart = maxOf(0, changedIndices[idx] - context)
        var lastChanged = changedIndices[idx]
        idx++
        while (idx < changedIndices.size && changedIndices[idx] - lastChanged <= context * 2 + 1) {
            lastChanged = changedIndices[idx]
            idx++
        }
        val hunkEnd = minOf(ops.lastIndex, lastChanged + context)
        sb.appendLine("@@ hunk @@")
        for (k in hunkStart..hunkEnd) {
            sb.append(ops[k].first).appendLine(ops[k].second)
        }
    }
    return sb.toString().trimEnd().take(24_000)
}

// --- Remote Projects, Resource Directory Listing & Completions ---

fun AhpParser.parseListProjectsResult(result: JsonElement): List<RemoteProjectInfo> {
    val arr = when (result) {
        is JsonArray -> result
        is JsonObject -> (result["projects"] as? JsonArray) ?: (result["items"] as? JsonArray)
        else -> null
    } ?: return emptyList()
    return arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val rawPath = o["path"]?.jsonPrimitive?.contentOrNull
            ?: o["directory"]?.jsonPrimitive?.contentOrNull
            ?: o["uri"]?.jsonPrimitive?.contentOrNull
            ?: return@mapNotNull null
        // The CLI stores Windows projects as extended-length paths (`\\?\C:\...`), which file URIs cannot carry.
        val cleanPath = rawPath.removePrefix("file:///").removePrefix("file://")
            .removePrefix("\\\\?\\").removePrefix("//?/")
        val name = o["name"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
            ?: cleanPath.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
        val id = o["id"]?.jsonPrimitive?.contentOrNull ?: cleanPath
        val defaultBranch = o["defaultBranch"]?.jsonPrimitive?.contentOrNull
            ?: (o["git"] as? JsonObject)?.get("branch")?.jsonPrimitive?.contentOrNull
            ?: ""
        val status = o["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
        RemoteProjectInfo(
            id = id,
            name = name,
            path = cleanPath,
            defaultBranch = defaultBranch,
            status = status
        )
    }
}

fun AhpParser.parseResourceListResult(result: JsonObject): List<RemoteResourceEntry> {
    val arr = (result["entries"] as? JsonArray) ?: return emptyList()
    return arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val type = o["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        RemoteResourceEntry(
            name = name,
            isDirectory = type.equals("directory", ignoreCase = true) || type.equals("dir", ignoreCase = true)
        )
    }.sortedWith(compareByDescending<RemoteResourceEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
}

fun AhpParser.parseCompletionsResult(result: JsonObject): List<ChatCompletionItem> {
    val arr = (result["items"] as? JsonArray) ?: return emptyList()
    return arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val insertText = o["insertText"]?.jsonPrimitive?.contentOrNull
            ?: o["text"]?.jsonPrimitive?.contentOrNull
            ?: return@mapNotNull null
        val attachment = o["attachment"] as? JsonObject
        val rawLabel = attachment?.get("label")?.jsonPrimitive?.contentOrNull
            ?: o["label"]?.jsonPrimitive?.contentOrNull
            ?: insertText
        val displayKind = attachment?.get("displayKind")?.jsonPrimitive?.contentOrNull
            ?: o["kind"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val rawDetail = o["detail"]?.jsonPrimitive?.contentOrNull
            ?: o["description"]?.jsonPrimitive?.contentOrNull
            ?: attachment?.get("description")?.jsonPrimitive?.contentOrNull
            ?: ""
        val trimmedInsert = insertText.trim()
        // Copilot CLI slash completions often send the description as `label` and `/cmd ` as `insertText`
        val isTokenHiddenByLabel = trimmedInsert.isNotEmpty() &&
            (trimmedInsert.startsWith("/") || trimmedInsert.startsWith("@") || trimmedInsert.startsWith("#")) &&
            !rawLabel.contains(trimmedInsert, ignoreCase = true)
        val label = if (isTokenHiddenByLabel) trimmedInsert else rawLabel
        val detail = if (isTokenHiddenByLabel) {
            rawDetail.ifBlank { rawLabel }
        } else {
            rawDetail
        }
        ChatCompletionItem(
            insertText = insertText,
            label = label,
            detail = detail,
            displayKind = displayKind,
            rangeStart = o["rangeStart"]?.jsonPrimitive?.intOrNull,
            rangeEnd = o["rangeEnd"]?.jsonPrimitive?.intOrNull
        )
    }
}

fun AhpParser.parseActiveClients(arr: JsonArray?): List<ActiveClientInfo> {
    if (arr == null) return emptyList()
    return arr.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val id = obj["clientId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull.orEmpty()
        ActiveClientInfo(clientId = id, displayName = displayName)
    }
}

fun AhpParser.parseActiveSessionUris(arr: JsonArray?): Set<String> {
    if (arr == null) return emptySet()
    val result = LinkedHashSet<String>()
    for (el in arr) {
        val uri = when (el) {
            is JsonPrimitive -> el.contentOrNull
            is JsonObject -> el["resource"]?.jsonPrimitive?.contentOrNull
                ?: el["sessionUri"]?.jsonPrimitive?.contentOrNull
                ?: el["uri"]?.jsonPrimitive?.contentOrNull
                ?: el["id"]?.jsonPrimitive?.contentOrNull?.let {
                    if (it.startsWith("ahp-session:/")) it else "ahp-session:/$it"
                }
            else -> null
        }
        if (!uri.isNullOrBlank()) result.add(uri)
    }
    return result
}

fun AhpParser.parseUsageInfo(usageObj: JsonObject?): SessionUsageInfo? {
    if (usageObj == null) return null
    val cur = usageObj["currentTokens"]?.jsonPrimitive?.longOrNull ?: 0L
    val lim = usageObj["tokenLimit"]?.jsonPrimitive?.longOrNull ?: 0L
    if (lim <= 0L && cur <= 0L) return null
    val sys = usageObj["systemTokens"]?.jsonPrimitive?.longOrNull
    val tools = usageObj["toolDefinitionsTokens"]?.jsonPrimitive?.longOrNull
    val conv = usageObj["conversationTokens"]?.jsonPrimitive?.longOrNull
    return SessionUsageInfo(
        currentTokens = cur,
        tokenLimit = lim,
        systemTokens = sys,
        toolDefinitionsTokens = tools,
        conversationTokens = conv
    )
}

fun AhpParser.parseAutoModeResolution(el: JsonElement?): AutoModeResolution? {
    val obj = el as? JsonObject ?: return null
    val chosen = obj["chosenModel"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: return null
    val reason = obj["selectionReason"]?.jsonPrimitive?.contentOrNull.orEmpty()
    return AutoModeResolution(chosenModel = chosen, selectionReason = reason)
}

fun AhpParser.parseBackgroundTasksHintCount(el: JsonElement?): Int {
    if (el == null || el is JsonNull) return 0
    return when (el) {
        is JsonPrimitive -> el.intOrNull ?: if (el.booleanOrNull == true) 1 else 0
        is JsonArray -> el.size
        is JsonObject -> el["count"]?.jsonPrimitive?.intOrNull
            ?: el["runningCount"]?.jsonPrimitive?.intOrNull
            ?: el["activeCount"]?.jsonPrimitive?.intOrNull
            ?: (el["tasks"] as? JsonArray)?.size
            ?: if (el["hasRunning"]?.jsonPrimitive?.booleanOrNull == true) 1 else 0
    }
}

fun AhpParser.parseBackgroundWorkItem(obj: JsonObject): BackgroundWorkItem? {
    val id = obj["id"]?.jsonPrimitive?.contentOrNull
        ?: obj["taskId"]?.jsonPrimitive?.contentOrNull
        ?: obj["shellId"]?.jsonPrimitive?.contentOrNull
        ?: obj["agentId"]?.jsonPrimitive?.contentOrNull
        ?: return null
    val kind = obj["kind"]?.jsonPrimitive?.contentOrNull
        ?: obj["type"]?.jsonPrimitive?.contentOrNull
        ?: "shell"
    val label = obj["title"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
        ?: obj["description"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
        ?: obj["command"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
        ?: obj["name"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
        ?: id
    val status = obj["status"]?.jsonPrimitive?.contentOrNull
        ?: obj["state"]?.jsonPrimitive?.contentOrNull
        ?: "running"
    val detail = obj["outputPreview"]?.jsonPrimitive?.contentOrNull
        ?: obj["command"]?.jsonPrimitive?.contentOrNull
        ?: obj["detail"]?.jsonPrimitive?.contentOrNull
        ?: ""
    val resourceUri = obj["resource"]?.jsonPrimitive?.contentOrNull
        ?: obj["resourceUri"]?.jsonPrimitive?.contentOrNull
        ?: obj["terminalUri"]?.jsonPrimitive?.contentOrNull
        ?: obj["channel"]?.jsonPrimitive?.contentOrNull
    return BackgroundWorkItem(
        id = id,
        kind = kind,
        label = label.take(120),
        status = status,
        detail = detail.take(240),
        resourceUri = resourceUri?.takeIf { it.isNotBlank() }
    )
}

fun AhpParser.parseBackgroundTasksResult(result: JsonObject): List<BackgroundWorkItem> {
    val arr = (result["tasks"] as? JsonArray)
        ?: (result["items"] as? JsonArray)
        ?: (result["work"] as? JsonArray)
        ?: return emptyList()
    return arr.mapNotNull { (it as? JsonObject)?.let(::parseBackgroundWorkItem) }
}

fun AhpParser.parseAutopilotObjectiveResult(result: JsonObject): AutopilotObjectiveInfo? {
    val obj = (result["state"] as? JsonObject) ?: (result["objectiveState"] as? JsonObject) ?: result
    val objective = obj["objective"]?.jsonPrimitive?.contentOrNull
        ?: obj["goal"]?.jsonPrimitive?.contentOrNull
        ?: obj["title"]?.jsonPrimitive?.contentOrNull
        ?: obj["summary"]?.jsonPrimitive?.contentOrNull
        ?: ""
    val status = obj["status"]?.jsonPrimitive?.contentOrNull
        ?: obj["phase"]?.jsonPrimitive?.contentOrNull
        ?: ""
    val step = obj["currentStep"]?.jsonPrimitive?.contentOrNull
        ?: obj["nextStep"]?.jsonPrimitive?.contentOrNull
        ?: obj["detail"]?.jsonPrimitive?.contentOrNull
        ?: ""
    if (objective.isBlank() && status.isBlank() && step.isBlank()) return null
    return AutopilotObjectiveInfo(objective = objective, status = status, stepSummary = step)
}

fun AhpParser.parseInputNeededAlert(obj: JsonObject?): SessionInputNeededAlert? {
    if (obj == null) return null
    val id = obj["id"]?.jsonPrimitive?.contentOrNull
        ?: obj["requestId"]?.jsonPrimitive?.contentOrNull
        ?: obj["toolCallId"]?.jsonPrimitive?.contentOrNull
        ?: return null
    val kind = obj["kind"]?.jsonPrimitive?.contentOrNull
        ?: obj["type"]?.jsonPrimitive?.contentOrNull
        ?: ""
    val title = obj["title"]?.jsonPrimitive?.contentOrNull
        ?: obj["confirmationTitle"]?.jsonPrimitive?.contentOrNull
        ?: obj["toolName"]?.jsonPrimitive?.contentOrNull
        ?: ""
    val message = obj["message"]?.jsonPrimitive?.contentOrNull
        ?: obj["description"]?.jsonPrimitive?.contentOrNull
        ?: ""
    return SessionInputNeededAlert(id = id, kind = kind, title = title, message = message)
}

fun AhpParser.parseInputNeededList(arr: JsonArray?): List<SessionInputNeededAlert> {
    if (arr == null) return emptyList()
    return arr.mapNotNull { (it as? JsonObject)?.let(::parseInputNeededAlert) }
}

fun AhpParser.parseAutoTierSwitchFailure(el: JsonElement?): AutoTierFailureNotice? {
    val obj = el as? JsonObject ?: return null
    val requested = obj["requestedAutoTier"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: return null
    val effective = obj["effectiveAutoTier"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val reason = obj["reason"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val eventId = obj["eventId"]?.jsonPrimitive?.contentOrNull.orEmpty()
    return AutoTierFailureNotice(
        requestedTier = requested,
        effectiveTier = effective,
        reason = reason,
        eventId = eventId
    )
}

fun AhpParser.parseCheckpoints(el: JsonElement?): List<CheckpointSummary> {
    val arr = when (el) {
        is JsonArray -> el
        is JsonObject -> (el["checkpoints"] as? JsonArray) ?: (el["items"] as? JsonArray)
        else -> null
    } ?: return emptyList()
    return arr.mapNotNull { itemEl ->
        val obj = itemEl as? JsonObject ?: return@mapNotNull null
        val num = obj["checkpointNumber"]?.jsonPrimitive?.intOrNull
            ?: obj["number"]?.jsonPrimitive?.intOrNull
            ?: return@mapNotNull null
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
            ?: "检查点 #$num"
        val filename = obj["filename"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val tokensRemoved = obj["tokensRemoved"]?.jsonPrimitive?.longOrNull ?: 0L
        val messagesRemoved = obj["messagesRemoved"]?.jsonPrimitive?.intOrNull ?: 0
        CheckpointSummary(
            number = num,
            title = title,
            filename = filename,
            tokensRemoved = tokensRemoved,
            messagesRemoved = messagesRemoved
        )
    }.sortedByDescending { it.number }
}

fun AhpParser.parseGitHubReferences(el: JsonElement?): List<GitHubReferenceItem> {
    val arr = el as? JsonArray ?: return emptyList()
    return arr.mapNotNull { itemEl ->
        val obj = itemEl as? JsonObject ?: return@mapNotNull null
        val url = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        } ?: return@mapNotNull null
        val type = obj["referenceType"]?.jsonPrimitive?.contentOrNull
            ?: if (url.contains("/pull/")) "pr" else "issue"
        val repo = obj["repository"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val num = obj["number"]?.jsonPrimitive?.longOrNull
        val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        GitHubReferenceItem(
            referenceType = type,
            repository = repo,
            number = num,
            url = url,
            title = title
        )
    }.distinctBy { it.url }
}

fun AhpParser.parseReadPendingMessagesResult(result: JsonObject): List<PendingChatMessage> {
    val out = mutableListOf<PendingChatMessage>()
    val steeringSingle = result["steeringMessage"] as? JsonObject
    if (steeringSingle != null) {
        val id = steeringSingle["id"]?.jsonPrimitive?.contentOrNull ?: "steering-0"
        val text = steeringSingle["displayText"]?.jsonPrimitive?.contentOrNull
            ?: steeringSingle["text"]?.jsonPrimitive?.contentOrNull
            ?: (steeringSingle["message"] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            ?: ""
        if (text.isNotBlank()) out.add(PendingChatMessage(id = id, kind = "steering", text = text))
    }
    val steeringArr = result["steeringMessages"] as? JsonArray
    steeringArr?.forEachIndexed { idx, el ->
        val obj = el as? JsonObject ?: return@forEachIndexed
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: "steering-$idx"
        val text = obj["displayText"]?.jsonPrimitive?.contentOrNull
            ?: obj["text"]?.jsonPrimitive?.contentOrNull
            ?: (obj["message"] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            ?: ""
        if (text.isNotBlank() && out.none { it.id == id }) {
            out.add(PendingChatMessage(id = id, kind = "steering", text = text))
        }
    }
    val itemsArr = (result["items"] as? JsonArray) ?: (result["queuedMessages"] as? JsonArray)
    itemsArr?.forEachIndexed { idx, el ->
        val obj = el as? JsonObject ?: return@forEachIndexed
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: "queued-$idx"
        val kind = obj["kind"]?.jsonPrimitive?.contentOrNull ?: "queued"
        val text = obj["displayText"]?.jsonPrimitive?.contentOrNull
            ?: obj["text"]?.jsonPrimitive?.contentOrNull
            ?: (obj["message"] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            ?: ""
        if (text.isNotBlank() && out.none { it.id == id }) {
            out.add(PendingChatMessage(id = id, kind = kind, text = text))
        }
    }
    return out
}

fun AhpParser.parseChatDraftText(action: JsonObject): String? {
    val draftEl = action["draft"] ?: return null
    if (draftEl is JsonNull) return ""
    return when (draftEl) {
        is JsonPrimitive -> draftEl.contentOrNull.orEmpty()
        is JsonObject -> draftEl["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        else -> ""
    }
}

