package com.dmitrylab.homenode.ledger

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri

data class SyncedDraftEntry(
    val draftId: String,
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long
)

object LedgerSyncClient {

    private const val AUTHORITY = "dev.dmitrylab.ledger.sync"
    private val DRAFTS_URI: Uri = Uri.parse("content://$AUTHORITY/drafts")

    fun listConfirmedDrafts(resolver: ContentResolver): List<SyncedDraftEntry> {
        val items = mutableListOf<SyncedDraftEntry>()
        resolver.query(DRAFTS_URI, null, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow("draft_id")
            val nameIdx = cursor.getColumnIndexOrThrow("file_name")
            val shaIdx = cursor.getColumnIndexOrThrow("sha256")
            val sizeIdx = cursor.getColumnIndexOrThrow("size_bytes")
            while (cursor.moveToNext()) {
                val draftId = cursor.getString(idIdx) ?: continue
                val fileName = cursor.getString(nameIdx) ?: continue
                val sha256 = cursor.getString(shaIdx) ?: continue
                val sizeBytes = if (cursor.isNull(sizeIdx)) 0L else cursor.getLong(sizeIdx)
                items += SyncedDraftEntry(
                    draftId = draftId,
                    fileName = fileName,
                    sha256 = sha256,
                    sizeBytes = sizeBytes
                )
            }
        }
        return items
    }

    fun readDraftBytes(resolver: ContentResolver, fileName: String): ByteArray? {
        val uri = DRAFTS_URI.buildUpon().appendPath(fileName).build()
        return resolver.openInputStream(uri)?.use { it.readBytes() }
    }

    fun markDraftSent(
        resolver: ContentResolver,
        fileName: String,
        expectedSha256: String,
        pickedUpAt: String,
        ackedDbAt: String,
        batchId: String
    ): Boolean {
        val uri = DRAFTS_URI.buildUpon().appendPath(fileName).build()
        val values = ContentValues().apply {
            put("expected_sha256", expectedSha256)
            put("picked_up_at", pickedUpAt)
            put("acked_db_at", ackedDbAt)
            put("batch_id", batchId)
        }
        return resolver.update(uri, values, null, null) > 0
    }
}
