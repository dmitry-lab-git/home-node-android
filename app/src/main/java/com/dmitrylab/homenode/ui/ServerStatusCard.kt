package com.dmitrylab.homenode.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmitrylab.homenode.server.ServerStatus

const val LOCAL_SERVER_URL = "http://127.0.0"

@Composable
fun ServerStatusCard(
    status: ServerStatus,
    lastError: String?,
    onToggle: () -> Unit,
    onCopied: (String) -> Unit
) {
    val context = LocalContext.current
    val isActive = status == ServerStatus.RUNNING || status == ServerStatus.STARTING
    val isTransitioning = status == ServerStatus.STARTING || status == ServerStatus.STOPPING
    val statusLabel = when (status) {
        ServerStatus.STOPPED -> "Сервер остановлен"
        ServerStatus.STARTING -> "Запуск сервера..."
        ServerStatus.RUNNING -> "Сервер запущен на порту 8080"
        ServerStatus.STOPPING -> "Остановка сервера..."
    }
    val dotAlpha = if (status == ServerStatus.RUNNING) {
        rememberInfiniteTransition(label = "serverPulse").animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
            label = "dotAlpha"
        ).value
    } else 1f
    val dotColor = when (status) {
        ServerStatus.RUNNING -> Color(0xFF2E7D32)
        ServerStatus.STARTING, ServerStatus.STOPPING -> Color(0xFFF9A825)
        ServerStatus.STOPPED -> Color(0xFF9E9E9E)
    }

    Text("HomeNode API", fontSize = 22.sp)
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).alpha(dotAlpha).background(dotColor, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(statusLabel, fontSize = 15.sp)
    }
    Text(
        text = "Локально: $LOCAL_SERVER_URL (нажмите для копирования)",
        fontSize = 12.sp,
        modifier = Modifier.clickable {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("HomeNode URL", LOCAL_SERVER_URL))
            onCopied("Скопировано: $LOCAL_SERVER_URL")
        }.padding(vertical = 2.dp)
    )
    if (lastError != null) {
        Spacer(Modifier.height(4.dp))
        Text("Ошибка: $lastError", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
    }
    Spacer(Modifier.height(10.dp))
    Button(enabled = !isTransitioning, onClick = onToggle) {
        Text(if (isActive) "Выключить сервер" else "Включить сервер")
    }
}
