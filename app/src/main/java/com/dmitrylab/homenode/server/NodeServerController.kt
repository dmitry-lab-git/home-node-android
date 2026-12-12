package com.dmitrylab.homenode.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO as ClientCIO
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.cio.CIO as ServerCIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.thread

const val DEFAULT_LINUX_NODE_URL = "http://192.168.43.218:8090"

enum class ServerStatus { STOPPED, STARTING, RUNNING, STOPPING }

object NodeServerController {
    private val mutex = Mutex()
    private var engine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val client = HttpClient(ClientCIO)

    private val _status = MutableStateFlow(ServerStatus.STOPPED)
    val status: StateFlow<ServerStatus> = _status.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    suspend fun pingLinuxHousehold(linuxBaseUrl: String = DEFAULT_LINUX_NODE_URL): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            val url = "${linuxBaseUrl.trimEnd('/')}/api/v1/projects/household/ping"
            val response = client.get(url)
            response.status.value to response.bodyAsText()
        }

    suspend fun start(
        port: Int = 8080,
        host: String = "0.0.0.0",
        linuxBaseUrl: String = DEFAULT_LINUX_NODE_URL
    ) = mutex.withLock {
        if (engine != null || _status.value == ServerStatus.RUNNING || _status.value == ServerStatus.STARTING) {
            return@withLock
        }
        _status.value = ServerStatus.STARTING
        _lastError.value = null

        val started = CompletableDeferred<EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>>()
        thread(isDaemon = true, name = "homenode-cio-start") {
            try {
                val created = embeddedServer(ServerCIO, port = port, host = host) {
                    routing {
                        get("/") { call.respondText("HomeNode API is running!") }
                        get("/api/tt/stats") {
                            call.respondText("""{"up":1048576,"down":5242880}""", ContentType.Application.Json)
                        }
                        get("/api/linux/household/ping") {
                            runCatching { pingLinuxHousehold(linuxBaseUrl) }
                                .onSuccess { (code, body) ->
                                    _lastError.value = null
                                    call.respondText(body, ContentType.Application.Json, HttpStatusCode.fromValue(code))
                                }
                                .onFailure { e ->
                                    val msg = (e.message ?: e::class.simpleName ?: "Linux error")
                                        .replace("\\", "\\\\").replace("\"", "\\\"")
                                    _lastError.value = msg
                                    call.respondText(
                                        """{"ok":false,"data":null,"error":{"code":"LINUX_UNREACHABLE","message":"$msg"}}""",
                                        ContentType.Application.Json,
                                        HttpStatusCode.BadGateway
                                    )
                                }
                        }
                    }
                }.apply { start(wait = false) }
                if (!started.complete(created)) {
                    runCatching { created.stop(200, 1000) }
                }
            } catch (t: Throwable) {
                started.completeExceptionally(t)
            }
        }

        try {
            engine = withTimeout(8_000L) { started.await() }
            _status.value = ServerStatus.RUNNING
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            engine = null
            _lastError.value = "${t::class.simpleName}: ${t.message ?: "start failed"}"
            _status.value = ServerStatus.STOPPED
        }
    }

    suspend fun stop() = mutex.withLock {
        val currentEngine = engine ?: run {
            _status.value = ServerStatus.STOPPED
            return@withLock
        }
        _status.value = ServerStatus.STOPPING
        try {
            withContext(Dispatchers.IO) { currentEngine.stop(500, 2000) }
        } catch (t: Throwable) {
            _lastError.value = "${t::class.simpleName}: ${t.message}"
        } finally {
            engine = null
            _status.value = ServerStatus.STOPPED
        }
    }
}
