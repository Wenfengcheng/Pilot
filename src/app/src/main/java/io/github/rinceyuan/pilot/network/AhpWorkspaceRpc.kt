package io.github.rinceyuan.pilot.network

import io.github.rinceyuan.pilot.data.ConfigCompletionItem
import io.github.rinceyuan.pilot.data.EnvironmentInfo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** JSON-RPC error from the host, keeping the structured `data` payload (AHP `PermissionDeniedErrorData` etc.). */
class AhpRpcException(
    val code: Int,
    val rpcMessage: String,
    val data: JsonElement?
) : IllegalStateException("RPC $code: $rpcMessage") {
    /** `PermissionDenied` (-32009) with a `resourceRequest` that would unlock the operation. */
    fun permissionRequest(): ResourceGrant? {
        if (code != AHP_PERMISSION_DENIED) return null
        val req = (data as? JsonObject)?.get("request") as? JsonObject ?: return null
        val uri = req["uri"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val read = req["read"]?.jsonPrimitive?.booleanOrNull
        val write = req["write"]?.jsonPrimitive?.booleanOrNull ?: false
        return ResourceGrant(uri = uri, read = read ?: !write, write = write)
    }

    companion object {
        const val AHP_PERMISSION_DENIED = -32009
    }
}

data class ResourceGrant(val uri: String, val read: Boolean, val write: Boolean)

/** Asks the host to grant this client access to [grant] (`resourceRequest`); the host may prompt locally. */
suspend fun AhpSessionClient.requestResourceAccess(grant: ResourceGrant) {
    rpcCall(
        "resourceRequest",
        buildJsonObject {
            put("channel", "ahp-root://")
            put("uri", grant.uri)
            if (grant.read) put("read", true)
            if (grant.write) put("write", true)
        },
        timeoutMs = 60_000
    )
}

/** Branch candidates for `createSession` config `checkoutBranch` in [workingDirectory]. */
suspend fun AhpSessionClient.fetchCheckoutBranches(
    token: String,
    env: EnvironmentInfo,
    workingDirectory: String,
    query: String? = null
): List<ConfigCompletionItem> {
    ensureConnected(token, env)
    val res = rpcCall(
        "sessionConfigCompletions",
        buildJsonObject {
            put("channel", "ahp-root://")
            put("provider", "copilot")
            put("workingDirectory", toFileUri(workingDirectory))
            put("config", buildJsonObject {})
            put("property", "checkoutBranch")
            query?.takeIf { it.isNotBlank() }?.let { put("query", it) }
        },
        timeoutMs = 12_000
    )
    return AhpWorkspaceParser.parseConfigCompletions(res)
}

suspend fun AhpSessionClient.addRemoteProject(token: String, env: EnvironmentInfo, path: String) {
    ensureConnected(token, env)
    rpcCall(
        "extensions/addProject",
        buildJsonObject {
            put("channel", "ahp-root://")
            put("path", path)
        },
        timeoutMs = 20_000
    )
}

/** Clones [url] on the host (`extensions/cloneProject`); the host chooses the destination. */
suspend fun AhpSessionClient.cloneRemoteProject(token: String, env: EnvironmentInfo, url: String) {
    ensureConnected(token, env)
    rpcCall(
        "extensions/cloneProject",
        buildJsonObject {
            put("channel", "ahp-root://")
            put("url", url)
        },
        timeoutMs = 300_000
    )
}

suspend fun AhpSessionClient.removeRemoteProject(token: String, env: EnvironmentInfo, id: String) {
    ensureConnected(token, env)
    rpcCall(
        "extensions/removeProject",
        buildJsonObject {
            put("channel", "ahp-root://")
            put("id", id)
        },
        timeoutMs = 20_000
    )
}

internal object AhpWorkspaceParser {
    fun parseConfigCompletions(el: JsonElement?): List<ConfigCompletionItem> =
        ((el as? JsonObject)?.get("items") as? JsonArray).orEmpty().mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val value = o["value"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            ConfigCompletionItem(
                value = value,
                label = o["label"]?.jsonPrimitive?.contentOrNull?.ifBlank { null } ?: value,
                description = o["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }
}
