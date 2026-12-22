package com.dmitrylab.homenode.household

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri

data class SyncedDraftEntry(
    val draftId: String,
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long,
    val folder: String = "requests"
)

object HouseholdSyncClient {

    private const val AUTHORITY = "dev.dmitrylab.household.sync"

    private fun folderUri(folder: String): Uri = Uri.parse("content://$AUTHORITY/$folder")

    fun listConfirmed(resolver: ContentResolver, folder: String = "requests"): List<SyncedDraftEntry> {
        val items = mutableListOf<SyncedDraftEntry>()
        resolver.query(folderUri(folder), null, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex("record_id").takeIf { it >= 0 } ?: cursor.getColumnIndexOrThrow("draft_id")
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
                    sizeBytes = sizeBytes,
                    folder = folder
                )
            }
        }
        return items
    }

    fun listAllConfirmed(resolver: ContentResolver): List<SyncedDraftEntry> =
        listConfirmed(resolver, "requests") +
            listConfirmed(resolver, "snapshots") +
            listConfirmed(resolver, "attachments")

    fun readBytes(resolver: ContentResolver, entry: SyncedDraftEntry): ByteArray? {
        val uri = folderUri(entry.folder).buildUpon().appendPath(entry.fileName).build()
        return resolver.openInputStream(uri)?.use { it.readBytes() }
    }

    fun markSent(
        resolver: ContentResolver,
        entry: SyncedDraftEntry,
        pickedUpAt: String,
        ackedDbAt: String,
        batchId: String
    ): Boolean {
        val uri = folderUri(entry.folder).buildUpon().appendPath(entry.fileName).build()
        val values = ContentValues().apply {
            put("expected_sha256", entry.sha256)
            put("picked_up_at", pickedUpAt)
            put("acked_db_at", ackedDbAt)
            put("batch_id", batchId)
        }
        return resolver.update(uri, values, null, null) > 0
    }
}
