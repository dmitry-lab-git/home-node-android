package com.dmitrylab.homenode.ledger

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dmitrylab.homenode.server.DEFAULT_LINUX_NODE_URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class LedgerCommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_LEDGER_COMMAND) return
        val cmd = intent.getStringExtra(EXTRA_COMMAND) ?: return
        val pending = goAsync()
        val appCtx = context.applicationContext
        val url = appCtx.getSharedPreferences("homenode_sync", Context.MODE_PRIVATE)
            .getString("linux_base_url", DEFAULT_LINUX_NODE_URL)
            ?.trim()
            ?.ifBlank { DEFAULT_LINUX_NODE_URL }
            ?: DEFAULT_LINUX_NODE_URL

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val res = runCatching {
                    when (cmd) {
                        CMD_FETCH_REPORT -> LedgerReconcileClient.fetchReport(appCtx.contentResolver, url)
                        CMD_RUN_RECONCILE -> LedgerReconcileClient.runReconcile(appCtx.contentResolver, url)
                        else -> throw IllegalArgumentException("Unknown command: $cmd")
                    }
                }
                val reply = Intent(ACTION_ACCOUNTS_UPDATED).apply {
                    setPackage("dev.dmitrylab.ledger")
                    putExtra(EXTRA_COMMAND, cmd)
                    putExtra(EXTRA_OK, res.isSuccess)
                    putExtra(EXTRA_MESSAGE, res.getOrElse { "Ошибка: ${it.message}" })
                }
                appCtx.sendBroadcast(reply, "dev.dmitrylab.ledger.permission.SYNC")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_LEDGER_COMMAND = "com.dmitrylab.homenode.ACTION_LEDGER_COMMAND"
        const val ACTION_ACCOUNTS_UPDATED = "dev.dmitrylab.ledger.ACTION_ACCOUNTS_UPDATED"
        const val EXTRA_COMMAND = "command"
        const val EXTRA_OK = "ok"
        const val EXTRA_MESSAGE = "message"
        const val CMD_FETCH_REPORT = "accounts_report"
        const val CMD_RUN_RECONCILE = "reconcile"
    }
}
