package com.dmitrylab.homenode.household

import android.content.ContentResolver
import android.net.Uri
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object HouseholdReconcileClient {

    private val client = HttpClient(CIO)
    private val json = Json { ignoreUnknownKeys = true }
    private val providerUri = Uri.parse("content://dev.dmitrylab.household.sync")

    suspend fun fetchReport(resolver: ContentResolver, linuxBaseUrl: String): String {
        val url = "${linuxBaseUrl.trimEnd('/')}/api/v1/projects/household/ledger/accounts-report"
        val res = client.get(url)
        val body = res.bodyAsText()
        if (!res.status.isSuccess()) error("HTTP ${res.status.value}: $body")
        return pushToHousehold(resolver, body)
    }

    suspend fun runReconcile(resolver: ContentResolver, linuxBaseUrl: String): String {
        val url = "${linuxBaseUrl.trimEnd('/')}/api/v1/projects/household/ledger/reconcile"
        val res = client.post(url)
        val body = res.bodyAsText()
        if (!res.status.isSuccess()) error("HTTP ${res.status.value}: $body")
        return pushToHousehold(resolver, body)
    }

    private fun pushToHousehold(resolver: ContentResolver, body: String): String {
        val root = json.parseToJsonElement(body).jsonObject
        if (root["ok"]?.jsonPrimitive?.content != "true") {
            error("Linux error: ${root["error"]?.toString() ?: body}")
        }
        val data = root["data"]?.jsonObject ?: return "Пустой ответ"
        resolver.call(providerUri, "save_accounts_report", data.toString(), null)
        val accounts = data["accounts"]?.jsonArray.orEmpty()
        val verified = accounts.count {
            it.jsonObject["status"]?.jsonPrimitive?.content.equals("verified", ignoreCase = true)
        }
        val issues = data["pending_snapshots"]?.jsonArray?.size ?: 0
        return "Счетов verified: $verified/${accounts.size}, требуют внимания: $issues"
    }
}
