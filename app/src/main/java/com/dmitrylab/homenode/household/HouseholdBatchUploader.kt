package com.dmitrylab.homenode.household

import android.content.ContentResolver
import com.dmitrylab.homenode.server.DEFAULT_LINUX_NODE_URL
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.util.UUID

data class BatchDraftAck(val draftId: String, val sha256: String, val status: String) {
    val canMarkSent: Boolean get() = status == "inserted" || status == "duplicate"
}

data class BatchUploadResult(val batchId: String, val pickedUpAt: String, val acks: List<BatchDraftAck>)

object HouseholdBatchUploader {

    private val client = HttpClient(CIO)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun uploadBatch(
        resolver: ContentResolver,
        entries: List<SyncedDraftEntry>,
        linuxBaseUrl: String = DEFAULT_LINUX_NODE_URL
    ): BatchUploadResult {
        val pickedUpAt = Instant.now().toString()
        val loaded = entries.mapNotNull { e -> HouseholdSyncClient.readBytes(resolver, e)?.let { e to it } }
        val batchId = "$pickedUpAt-${UUID.randomUUID().toString().take(8)}"
        if (loaded.isEmpty()) return BatchUploadResult(batchId, pickedUpAt, emptyList())

        val drafts = loaded.filter { it.first.folder == "requests" }
        val snapshots = loaded.filter { it.first.folder == "snapshots" }
        val receipts = loaded.filter { it.first.folder == "attachments" }

        val manifest = buildJsonObject {
            put("schema_version", JsonPrimitive(1))
            put("batch_id", JsonPrimitive(batchId))
            put("source_app", JsonPrimitive("dev.dmitrylab.household"))
            put("source_device", JsonPrimitive("SM-J710F"))
            put("created_at", JsonPrimitive(pickedUpAt))
            put("requests", buildJsonArray {
                drafts.forEach { (e, b) ->
                    add(buildJsonObject {
                        put("record_id", JsonPrimitive(e.draftId))
                        put("path", JsonPrimitive("requests/${e.fileName}"))
                        put("sha256", JsonPrimitive(e.sha256))
                        put("size_bytes", JsonPrimitive(b.size))
                    })
                }
            })
            put("snapshots", buildJsonArray {
                snapshots.forEach { (e, b) ->
                    add(buildJsonObject {
                        put("snapshot_id", JsonPrimitive(e.draftId))
                        put("path", JsonPrimitive("snapshots/${e.fileName}"))
                        put("sha256", JsonPrimitive(e.sha256))
                        put("size_bytes", JsonPrimitive(b.size))
                    })
                }
            })
            put("attachments", buildJsonArray {
                receipts.forEach { (e, b) ->
                    add(buildJsonObject {
                        put("attachment_id", JsonPrimitive(e.draftId))
                        put("path", JsonPrimitive("attachments/${e.fileName}"))
                        put("sha256", JsonPrimitive(e.sha256))
                        put("size_bytes", JsonPrimitive(b.size))
                        put("mime_type", JsonPrimitive(mimeFor(e.fileName)))
                        put("is_important", JsonPrimitive(e.fileName.startsWith("IMP__")))
                    })
                }
            })
        }.toString()

        val url = "${linuxBaseUrl.trimEnd('/')}/api/v1/projects/household/household/batches"
        val response = client.submitFormWithBinaryData(
            url = url,
            formData = formData {
                append("manifest", manifest)
                loaded.forEach { (e, bytes) ->
                    val relPath = "${e.folder}/${e.fileName}"
                    append("files", bytes, Headers.build {
                        append(HttpHeaders.ContentType, mimeFor(e.fileName))
                        append(HttpHeaders.ContentDisposition, "filename=\"$relPath\"")
                    })
                }
            }
        )
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) error("HTTP ${response.status.value}: $body")
        return BatchUploadResult(batchId, pickedUpAt, parseAcks(body))
    }

    private fun mimeFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "json" -> "application/json"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        else -> "application/octet-stream"
    }

    private fun parseAcks(body: String): List<BatchDraftAck> {
        val root: JsonObject = json.parseToJsonElement(body).jsonObject
        if (root["ok"]?.jsonPrimitive?.content != "true") {
            error("Linux error: ${root["error"]?.toString() ?: body}")
        }
        val data = root["data"]?.jsonObject ?: return emptyList()
        return parseSection(data["requests"]?.jsonArray, "record_id") +
            parseSection(data["snapshots"]?.jsonArray, "snapshot_id") +
            parseSection(data["attachments"]?.jsonArray, "attachment_id")
    }

    private fun parseSection(arr: JsonArray?, idKey: String): List<BatchDraftAck> =
        arr.orEmpty().mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj[idKey]?.jsonPrimitive?.content ?: return@mapNotNull null
            val sha = obj["sha256"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val st = obj["status"]?.jsonPrimitive?.content ?: return@mapNotNull null
            BatchDraftAck(id, sha, st)
        }
}
