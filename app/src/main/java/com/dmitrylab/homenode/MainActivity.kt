package com.dmitrylab.homenode

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dmitrylab.homenode.ledger.LedgerReconcileClient
import com.dmitrylab.homenode.ledger.LedgerSyncClient
import com.dmitrylab.homenode.ledger.LedgerSyncCoordinator
import com.dmitrylab.homenode.ledger.SyncedDraftEntry
import com.dmitrylab.homenode.household.HouseholdSyncClient
import com.dmitrylab.homenode.household.HouseholdSyncCoordinator
import com.dmitrylab.homenode.household.SyncedDraftEntry as HouseholdSyncedDraftEntry
import com.dmitrylab.homenode.server.DEFAULT_LINUX_NODE_URL
import com.dmitrylab.homenode.server.HomeNodeService
import com.dmitrylab.homenode.server.NodeServerController
import com.dmitrylab.homenode.server.ServerStatus
import com.dmitrylab.homenode.ui.ServerStatusCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val draftsState = mutableStateOf<List<SyncedDraftEntry>>(emptyList())
    private val householdDraftsState = mutableStateOf<List<HouseholdSyncedDraftEntry>>(emptyList())
    private val syncNoteState = mutableStateOf<String?>(null)
    private val linuxUrlState = mutableStateOf(DEFAULT_LINUX_NODE_URL)
    private val sendingState = mutableStateOf(false)

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            HomeNodeService.startService(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        linuxUrlState.value = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getString(KEY_LINUX_URL, DEFAULT_LINUX_NODE_URL) ?: DEFAULT_LINUX_NODE_URL

        setContent {
            val status by NodeServerController.status.collectAsState()
            val lastError by NodeServerController.lastError.collectAsState()
            val scope = rememberCoroutineScope()
            val isActive = status == ServerStatus.RUNNING || status == ServerStatus.STARTING

            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ServerStatusCard(
                            status = status,
                            lastError = lastError,
                            onToggle = {
                                if (isActive) HomeNodeService.stopService(this@MainActivity)
                                else startServerWithPermissionCheck()
                            },
                            onCopied = { syncNoteState.value = it }
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = linuxUrlState.value,
                            onValueChange = { value ->
                                linuxUrlState.value = value
                                getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                                    .edit().putString(KEY_LINUX_URL, value.trim()).apply()
                            },
                            label = { Text("home-node-linux URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) { LedgerSyncClient.listAllConfirmed(contentResolver) }
                                    }.onSuccess {
                                        draftsState.value = it
                                        syncNoteState.value = "Подтверждённых записей: ${it.size}"
                                    }.onFailure {
                                        syncNoteState.value = "Ошибка опроса: ${it.message}"
                                    }
                                }
                            }) { Text("Опросить Ledger") }

                            Button(
                                enabled = !sendingState.value && draftsState.value.isNotEmpty(),
                                onClick = {
                                    val batch = draftsState.value
                                    val url = linuxUrlState.value.trim()
                                    sendingState.value = true
                                    scope.launch {
                                        val res = runCatching {
                                            withContext(Dispatchers.IO) {
                                                LedgerSyncCoordinator.sendAndAck(contentResolver, batch, url)
                                            }
                                        }
                                        sendingState.value = false
                                        res.onSuccess { s ->
                                            draftsState.value = s.remaining
                                            syncNoteState.value = "Отправлено по ACK: ${s.deleted}, оставлено: ${s.held}"
                                        }.onFailure {
                                            syncNoteState.value = "Ошибка отправки: ${it.message}"
                                        }
                                    }
                                }
                            ) { Text(if (sendingState.value) "Отправка..." else "Отправить в Linux") }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) { HouseholdSyncClient.listAllConfirmed(contentResolver) }
                                    }.onSuccess {
                                        householdDraftsState.value = it
                                        syncNoteState.value = "Household подтверждённых записей: ${it.size}"
                                    }.onFailure {
                                        syncNoteState.value = "Ошибка опроса Household: ${it.message}"
                                    }
                                }
                            }) { Text("Опросить Household") }

                            Button(
                                enabled = !sendingState.value && householdDraftsState.value.isNotEmpty(),
                                onClick = {
                                    val batch = householdDraftsState.value
                                    val url = linuxUrlState.value.trim()
                                    sendingState.value = true
                                    scope.launch {
                                        val res = runCatching {
                                            withContext(Dispatchers.IO) {
                                                HouseholdSyncCoordinator.sendAndAck(contentResolver, batch, url)
                                            }
                                        }
                                        sendingState.value = false
                                        res.onSuccess { s ->
                                            householdDraftsState.value = s.remaining
                                            syncNoteState.value = "Household отправлено по ACK: ${s.deleted}, оставлено: ${s.held}"
                                        }.onFailure {
                                            syncNoteState.value = "Ошибка отправки Household: ${it.message}"
                                        }
                                    }
                                }
                            ) { Text(if (sendingState.value) "Отправка..." else "Отправить Household") }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !sendingState.value,
                                onClick = {
                                    val url = linuxUrlState.value.trim()
                                    sendingState.value = true
                                    scope.launch {
                                        val res = runCatching {
                                            withContext(Dispatchers.IO) { LedgerReconcileClient.fetchReport(contentResolver, url) }
                                        }
                                        sendingState.value = false
                                        syncNoteState.value = res.getOrElse { "Ошибка отчёта: ${it.message}" }
                                    }
                                }
                            ) { Text("Отчёт счетов") }

                            OutlinedButton(
                                enabled = !sendingState.value,
                                onClick = {
                                    val url = linuxUrlState.value.trim()
                                    sendingState.value = true
                                    scope.launch {
                                        val res = runCatching {
                                            withContext(Dispatchers.IO) { LedgerReconcileClient.runReconcile(contentResolver, url) }
                                        }
                                        sendingState.value = false
                                        syncNoteState.value = res.getOrElse { "Ошибка сверки: ${it.message}" }
                                    }
                                }
                            ) { Text("Акт сверки") }
                        }
                        syncNoteState.value?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                            items(draftsState.value, key = { it.fileName }) { item ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    Text(item.fileName, fontSize = 14.sp)
                                    Text("${item.sizeBytes} B · ${item.sha256.take(12)}", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startServerWithPermissionCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        HomeNodeService.startService(this)
    }

    companion object {
        private const val PREFS_NAME = "homenode_sync"
        private const val KEY_LINUX_URL = "linux_base_url"
    }
}
