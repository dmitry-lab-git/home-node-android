package com.dmitrylab.homenode.ledger

import android.content.ContentResolver
import java.time.Instant

data class SyncBatchSummary(
    val deleted: Int,
    val held: Int,
    val remaining: List<SyncedDraftEntry>
)

object LedgerSyncCoordinator {

    suspend fun sendAndAck(
        resolver: ContentResolver,
        batch: List<SyncedDraftEntry>,
        linuxBaseUrl: String
    ): SyncBatchSummary {
        val upload = LedgerBatchUploader.uploadDrafts(resolver, batch, linuxBaseUrl)
        val ackedAt = Instant.now().toString()
        val byId = upload.acks.associateBy { it.draftId }
        var marked = 0
        var held = 0

        batch.forEach { entry ->
            val ack = byId[entry.draftId]
            val okToMark = ack != null &&
                ack.canMarkSent &&
                ack.sha256.equals(entry.sha256, ignoreCase = true) &&
                LedgerSyncClient.markDraftSent(
                    resolver = resolver,
                    fileName = entry.fileName,
                    expectedSha256 = entry.sha256,
                    pickedUpAt = upload.pickedUpAt,
                    ackedDbAt = ackedAt,
                    batchId = upload.batchId
                )
            if (okToMark) marked++ else held++
        }

        val fresh = LedgerSyncClient.listConfirmedDrafts(resolver)
        return SyncBatchSummary(deleted = marked, held = held, remaining = fresh)
    }
}
