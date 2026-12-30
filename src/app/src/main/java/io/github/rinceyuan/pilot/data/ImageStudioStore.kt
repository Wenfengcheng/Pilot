package io.github.rinceyuan.pilot.data

import android.content.Context
import io.github.rinceyuan.pilot.ui.image.ImageStudioSession
import io.github.rinceyuan.pilot.ui.image.ImageStudioTurn
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Local disk store for multi-session AI Image Studio threads.
 * Persists metadata in `filesDir/image_studio/sessions.json` and PNG assets under `filesDir/image_studio/blobs/`,
 * capped to the latest [MAX_SESSIONS] sessions with automatic orphan-blob cleanup.
 */
class ImageStudioStore(context: Context) {
    private val rootDir = File(context.filesDir, "image_studio")
    private val blobsDir = File(rootDir, "blobs")
    private val indexFile = File(rootDir, "sessions.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class StoredTurn(
        val id: String,
        val prompt: String,
        val styleLabel: String? = null,
        val isEdit: Boolean = false,
        val sizeLabel: String = "1:1 方形",
        val sourceBlob: String? = null,
        val sourceLabel: String? = null,
        val resultBlob: String? = null,
        val errorMessage: String? = null
    )

    @Serializable
    private data class StoredSession(
        val id: String,
        val title: String,
        val updatedAtMs: Long,
        val turns: List<StoredTurn> = emptyList(),
        val referenceBlob: String? = null,
        val referenceLabel: String? = null
    )

    fun loadAll(): List<ImageStudioSession> = runCatching {
        if (!indexFile.exists()) return emptyList()
        val stored = json.decodeFromString<List<StoredSession>>(indexFile.readText())
        stored.sortedByDescending { it.updatedAtMs }.take(MAX_SESSIONS).map { s ->
            ImageStudioSession(
                id = s.id,
                title = s.title,
                updatedAtMs = s.updatedAtMs,
                turns = s.turns.map { t ->
                    ImageStudioTurn(
                        id = t.id,
                        prompt = t.prompt,
                        styleLabel = t.styleLabel,
                        isEdit = t.isEdit,
                        sizeLabel = t.sizeLabel,
                        sourceImageBytes = readBlob(t.sourceBlob),
                        sourceLabel = t.sourceLabel,
                        resultBytes = readBlob(t.resultBlob),
                        isLoading = false,
                        errorMessage = t.errorMessage
                    )
                },
                referenceBytes = readBlob(s.referenceBlob),
                referenceMimeType = "image/png",
                referenceLabel = s.referenceLabel
            )
        }
    }.getOrDefault(emptyList())

    fun saveAll(sessions: List<ImageStudioSession>) {
        runCatching {
            rootDir.mkdirs()
            blobsDir.mkdirs()
            val bounded = sessions
                .filter { it.turns.isNotEmpty() || it.referenceBytes != null }
                .sortedByDescending { it.updatedAtMs }
                .take(MAX_SESSIONS)
            val referencedBlobs = HashSet<String>()

            val stored = bounded.map { s ->
                val refBlob = writeBlob("ref_${s.id}.png", s.referenceBytes)?.also { referencedBlobs.add(it) }
                StoredSession(
                    id = s.id,
                    title = s.title,
                    updatedAtMs = s.updatedAtMs,
                    turns = s.turns.filterNot { it.isLoading }.map { t ->
                        val srcBlob = writeBlob("src_${t.id}.png", t.sourceImageBytes)?.also { referencedBlobs.add(it) }
                        val resBlob = writeBlob("res_${t.id}.png", t.resultBytes)?.also { referencedBlobs.add(it) }
                        StoredTurn(
                            id = t.id,
                            prompt = t.prompt,
                            styleLabel = t.styleLabel,
                            isEdit = t.isEdit,
                            sizeLabel = t.sizeLabel,
                            sourceBlob = srcBlob,
                            sourceLabel = t.sourceLabel,
                            resultBlob = resBlob,
                            errorMessage = t.errorMessage
                        )
                    },
                    referenceBlob = refBlob,
                    referenceLabel = s.referenceLabel
                )
            }
            val tmp = File(rootDir, "sessions.json.tmp")
            tmp.writeText(json.encodeToString(stored))
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(tmp.readText())
                tmp.delete()
            }
            // Garbage-collect unreferenced blobs
            blobsDir.listFiles()?.forEach { f ->
                if (f.name !in referencedBlobs) f.delete()
            }
        }
    }

    fun clearAll() {
        runCatching { rootDir.deleteRecursively() }
    }

    private fun writeBlob(name: String, bytes: ByteArray?): String? {
        if (bytes == null || bytes.isEmpty()) return null
        val file = File(blobsDir, name)
        if (!file.exists() || file.length().toInt() != bytes.size) {
            file.writeBytes(bytes)
        }
        return name
    }

    private fun readBlob(name: String?): ByteArray? {
        if (name.isNullOrBlank()) return null
        val file = File(blobsDir, name)
        return if (file.exists()) runCatching { file.readBytes() }.getOrNull() else null
    }

    companion object {
        const val MAX_SESSIONS = 20
    }
}
