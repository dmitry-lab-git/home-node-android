package com.dmitrylab.homenode.ledger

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

data class BatchDraftAck(
    val draftId: String,
    val sha256: String,
    val status: String
) {
    val canMarkSent: Boolean
        get() = status == "inserted" || status == "duplicate"
}

data class BatchUploadResult(
    val batchId: String,
    val pickedUpAt: String,
    val acks: List<BatchDraftAck>
)

object LedgerBatchUploader {

    private val client = HttpClient(CIO)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun uploadDrafts(
        resolver: ContentResolver,
        drafts: List<SyncedDraftEntry>,
        linuxBaseUrl: String = DEFAULT_LINUX_NODE_URL
    ): BatchUploadResult {
        val pickedUpAt = Instant.now().toString()
        val loaded = drafts.mapNotNull { entry ->
            val bytes = LedgerSyncClient.readDraftBytes(resolver, entry.fileName) ?: return@mapNotNull null
            entry to bytes
        }
        val batchId = "$pickedUpAt-${UUID.randomUUID().toString().take(8)}"
        if (loaded.isEmpty()) {
            return BatchUploadResult(batchId = batchId, pickedUpAt = pickedUpAt, acks = emptyList())
        }

        val manifest = buildJsonObject {
            put("schema_version", JsonPrimitive(1))
            put("batch_id", JsonPrimitive(batchId))
            put("source_app", JsonPrimitive("dev.dmitrylab.ledger"))
            put("source_device", JsonPrimitive("SM-J710F"))
            put("created_at", JsonPrimitive(pickedUpAt))
            put("drafts", buildJsonArray {
                loaded.forEach { (entry, bytes) ->
                    add(buildJsonObject {
                        put("draft_id", JsonPrimitive(entry.draftId))
                        put("path", JsonPrimitive("drafts/${entry.fileName}"))
                        put("sha256", JsonPrimitive(entry.sha256))
                        put("size_bytes", JsonPrimitive(bytes.size))
                    })
                }
            })
            put("unlinked_receipts", JsonArray(emptyList()))
        }.toString()

        val url = "${linuxBaseUrl.trimEnd('/')}/api/v1/projects/household/ledger/batches"
        val response = client.submitFormWithBinaryData(
            url = url,
            formData = formData {
                append("manifest", manifest)
                loaded.forEach { (entry, bytes) ->
                    val relPath = "drafts/${entry.fileName}"
                    append(
                        key = "files",
                        value = bytes,
                        headers = Headers.build {
                            append(HttpHeaders.ContentType, "application/json")
                            append(HttpHeaders.ContentDisposition, "filename=\"$relPath\"")
                        }
                    )
                }
            }
        )

        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            error("HTTP ${response.status.value}: $body")
        }
        return BatchUploadResult(batchId = batchId, pickedUpAt = pickedUpAt, acks = parseAcks(body))
    }

    private fun parseAcks(body: String): List<BatchDraftAck> {
        val root: JsonObject = json.parseToJsonElement(body).jsonObject
        val ok = root["ok"]?.jsonPrimitive?.content == "true"
        if (!ok) {
            val err = root["error"]?.toString() ?: body
            error("Linux error: $err")
        }
        val drafts = root["data"]?.jsonObject?.get("drafts")?.jsonArray ?: return emptyList()
        return drafts.mapNotNull { el ->
            val obj = el.jsonObject
            val draftId = obj["draft_id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val sha256 = obj["sha256"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val status = obj["status"]?.jsonPrimitive?.content ?: return@mapNotNull null
            BatchDraftAck(draftId = draftId, sha256 = sha256, status = status)
        }
    }
}
