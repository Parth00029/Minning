package com.example.stratum

import com.example.mining.FoundShare
import com.example.mining.MiningJob
import com.example.mining.MiningStatus
import com.example.mining.ProtocolLogEntry
import com.example.mining.ShareSubmitResult
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class StratumEndpoint(
    val host: String,
    val port: Int,
    val useTls: Boolean,
    val worker: String,
    val password: String
)

/**
 * Modular Stratum V1 network client supporting TCP and verified TLS sockets, DNS resolution,
 * automatic exponential-backoff reconnection, RTT latency tracking, and share submission.
 */
class StratumClient(
    private val scope: CoroutineScope,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 120_000
) {
    private val _status = MutableStateFlow(MiningStatus.DISCONNECTED)
    val status: StateFlow<MiningStatus> = _status.asStateFlow()

    private val _currentJob = MutableStateFlow<MiningJob?>(null)
    val currentJob: StateFlow<MiningJob?> = _currentJob.asStateFlow()

    private val _currentDifficulty = MutableStateFlow(1.0)
    val currentDifficulty: StateFlow<Double> = _currentDifficulty.asStateFlow()

    private val _latencyMs = MutableStateFlow<Long?>(null)
    val latencyMs: StateFlow<Long?> = _latencyMs.asStateFlow()

    private val _reconnectCount = MutableStateFlow(0)
    val reconnectCount: StateFlow<Int> = _reconnectCount.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _shareResults = MutableSharedFlow<ShareSubmitResult>(extraBufferCapacity = 64)
    val shareResults: SharedFlow<ShareSubmitResult> = _shareResults.asSharedFlow()

    private val _logs = MutableStateFlow<List<ProtocolLogEntry>>(emptyList())
    val logs: StateFlow<List<ProtocolLogEntry>> = _logs.asStateFlow()

    private val logSeq = AtomicLong(1L)
    private val rpcId = AtomicLong(1L)
    private val userWantsConnection = AtomicBoolean(false)
    private val writeMutex = Mutex()
    private val activeJobIds = ConcurrentHashMap.newKeySet<String>()
    private val pendingSubmits = ConcurrentHashMap<Long, Pair<FoundShare, Long>>()
    private val authId = AtomicLong(-1L)
    private val subscribeId = AtomicLong(-1L)
    private val subscribeSentAtMs = AtomicLong(0L)
    private val workerRef = AtomicInteger(0)

    @Volatile
    private var endpoint: StratumEndpoint? = null

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var writer: BufferedWriter? = null

    @Volatile
    private var extranonce1: String? = null

    @Volatile
    private var extranonce2Size: Int = 4

    @Volatile
    private var authorized: Boolean = false

    private var connectionLoopJob: Job? = null

    fun connect(config: StratumEndpoint) {
        val cleanHost = config.host.trim()
        if (cleanHost.isEmpty() || cleanHost.contains(" ") || cleanHost.contains("://")) {
            _lastError.value = "Enter a valid pool hostname without protocol prefix."
            appendLog("ERR", "Rejected invalid pool hostname: '$cleanHost'")
            return
        }
        if (config.port !in 1..65535) {
            _lastError.value = "Pool port must be between 1 and 65535."
            return
        }
        if (config.worker.isBlank()) {
            _lastError.value = "Worker username is required."
            return
        }

        disconnectInternal(resetReconnectCount = true)
        endpoint = config.copy(host = cleanHost)
        userWantsConnection.set(true)
        _lastError.value = null
        val epoch = workerRef.incrementAndGet()

        connectionLoopJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 2_000L
            while (isActive && userWantsConnection.get() && workerRef.get() == epoch) {
                val target = endpoint ?: break
                try {
                    _status.value = if (_reconnectCount.value > 0) {
                        MiningStatus.RECONNECTING
                    } else {
                        MiningStatus.AUTHENTICATING
                    }
                    appendLog("SYS", "Connecting to ${target.host}:${target.port} (TLS=${target.useTls})...")
                    openAndRunSession(target, epoch)
                    if (userWantsConnection.get() && workerRef.get() == epoch) {
                        _reconnectCount.value += 1
                        _status.value = MiningStatus.RECONNECTING
                        appendLog("SYS", "Connection closed. Reconnecting in ${backoffMs / 1000}s...")
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    }
                } catch (e: Exception) {
                    val msg = e.message ?: e.javaClass.simpleName
                    _lastError.value = "Pool connection error: $msg"
                    appendLog("ERR", "Connection error: $msg")
                    closeSocketQuietly()
                    if (userWantsConnection.get() && workerRef.get() == epoch) {
                        _reconnectCount.value += 1
                        _status.value = MiningStatus.RECONNECTING
                        appendLog("SYS", "Retrying in ${backoffMs / 1000}s...")
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    }
                }
            }
        }
    }

    fun disconnect() {
        disconnectInternal(resetReconnectCount = false)
        appendLog("SYS", "Disconnected by user.")
    }

    fun submitShare(share: FoundShare) {
        val target = endpoint ?: return
        if (!authorized || socket?.isConnected != true) {
            appendLog("ERR", "Cannot submit share ${share.nonceHex}: pool not authorized.")
            return
        }
        if (!activeJobIds.contains(share.jobId)) {
            _shareResults.tryEmit(
                ShareSubmitResult(
                    share = share,
                    status = "STALE",
                    reason = "Job ${share.jobId} was already invalidated by pool."
                )
            )
            appendLog("SYS", "Skipped stale share for job ${share.jobId}.")
            return
        }
        scope.launch(Dispatchers.IO) {
            val id = rpcId.getAndIncrement()
            val payload = StratumProtocolParser.buildSubmit(
                id = id,
                worker = target.worker,
                jobId = share.jobId,
                extranonce2 = share.extranonce2,
                nTime = share.nTime,
                nonceHex = share.nonceHex
            )
            pendingSubmits[id] = share to System.currentTimeMillis()
            sendLine(payload)
            appendLog("TX", "mining.submit job=${share.jobId} nonce=${share.nonceHex}")
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private suspend fun openAndRunSession(target: StratumEndpoint, epoch: Int) {
        authorized = false
        extranonce1 = null
        activeJobIds.clear()
        pendingSubmits.clear()

        val rawSocket = Socket()
        rawSocket.connect(InetSocketAddress(target.host, target.port), connectTimeoutMs)
        rawSocket.soTimeout = readTimeoutMs

        val finalSocket: Socket = if (target.useTls) {
            val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val sslSocket = sslFactory.createSocket(rawSocket, target.host, target.port, true) as SSLSocket
            sslSocket.startHandshake()
            // Strict hostname verification prevents MITM attacks on Stratum TLS endpoints.
            val hostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
            if (!hostnameVerifier.verify(target.host, sslSocket.session)) {
                sslSocket.close()
                throw SecurityException("TLS hostname verification failed for ${target.host}")
            }
            sslSocket
        } else {
            rawSocket
        }

        socket = finalSocket
        val outWriter = BufferedWriter(OutputStreamWriter(finalSocket.getOutputStream(), StandardCharsets.UTF_8))
        writer = outWriter
        val reader = BufferedReader(InputStreamReader(finalSocket.getInputStream(), StandardCharsets.UTF_8))

        _status.value = MiningStatus.AUTHENTICATING
        val subId = rpcId.getAndIncrement()
        subscribeId.set(subId)
        subscribeSentAtMs.set(System.currentTimeMillis())
        sendLine(StratumProtocolParser.buildSubscribe(subId))
        appendLog("TX", "mining.subscribe (id=$subId)")

        while (userWantsConnection.get() && workerRef.get() == epoch && !finalSocket.isClosed) {
            val line = readBoundedLine(reader) ?: break
            handleIncomingLine(line, target)
        }

        closeSocketQuietly()
    }

    private fun readBoundedLine(reader: BufferedReader): String? {
        val sb = StringBuilder()
        var total = 0
        while (true) {
            val ch = reader.read()
            if (ch == -1) {
                return if (sb.isEmpty()) null else sb.toString()
            }
            if (ch == '\n'.code) {
                return sb.toString()
            }
            if (ch != '\r'.code) {
                total++
                if (total > StratumProtocolParser.MAX_LINE_LENGTH_BYTES) {
                    throw IllegalStateException("Pool sent oversized message (>64 KB); closing socket.")
                }
                sb.append(ch.toChar())
            }
        }
    }

    private suspend fun handleIncomingLine(line: String, target: StratumEndpoint) {
        val msg = StratumProtocolParser.parseLine(line, subscribeId.get())
        when (msg) {
            is StratumProtocolParser.IncomingMessage.SubscribeResponse -> {
                val rtt = (System.currentTimeMillis() - subscribeSentAtMs.get()).coerceAtLeast(1L)
                _latencyMs.value = rtt
                extranonce1 = msg.extranonce1
                extranonce2Size = msg.extranonce2Size
                appendLog("RX", "Subscribed: ex1=${msg.extranonce1} ex2Size=${msg.extranonce2Size} (${rtt}ms)")
                val aId = rpcId.getAndIncrement()
                authId.set(aId)
                sendLine(StratumProtocolParser.buildAuthorize(aId, target.worker, target.password))
                appendLog("TX", "mining.authorize worker=${target.worker} (id=$aId)")
            }

            is StratumProtocolParser.IncomingMessage.BooleanResponse -> {
                when (msg.id) {
                    authId.get() -> {
                        if (msg.result) {
                            authorized = true
                            _status.value = MiningStatus.CONNECTED
                            _lastError.value = null
                            appendLog("RX", "Authorized successfully by pool.")
                        } else {
                            val err = msg.errorMessage ?: "Pool rejected worker credentials."
                            _lastError.value = "Auth failed: $err"
                            appendLog("ERR", "Authorization failed: $err")
                            userWantsConnection.set(false)
                            _status.value = MiningStatus.DISCONNECTED
                            closeSocketQuietly()
                        }
                    }

                    subscribeId.get() -> {
                        val err = msg.errorMessage ?: "Subscribe failed."
                        _lastError.value = "Subscribe failed: $err"
                        appendLog("ERR", "Subscribe failed: $err")
                    }

                    else -> {
                        val pending = pendingSubmits.remove(msg.id)
                        if (pending != null) {
                            val (share, sentAt) = pending
                            val rtt = (System.currentTimeMillis() - sentAt).coerceAtLeast(1L)
                            _latencyMs.value = rtt
                            if (msg.result) {
                                _shareResults.tryEmit(
                                    ShareSubmitResult(share = share, status = "ACCEPTED", latencyMs = rtt)
                                )
                                appendLog("RX", "SHARE ACCEPTED job=${share.jobId} nonce=${share.nonceHex} (${rtt}ms)")
                            } else {
                                val reason = msg.errorMessage ?: "Rejected by pool"
                                val isStale = reason.contains("stale", ignoreCase = true) ||
                                    reason.contains("job not found", ignoreCase = true)
                                _shareResults.tryEmit(
                                    ShareSubmitResult(
                                        share = share,
                                        status = if (isStale) "STALE" else "REJECTED",
                                        reason = reason,
                                        latencyMs = rtt
                                    )
                                )
                                appendLog("ERR", "SHARE ${if (isStale) "STALE" else "REJECTED"}: $reason")
                            }
                        } else {
                            appendLog("RX", "Response id=${msg.id} result=${msg.result}")
                        }
                    }
                }
            }

            is StratumProtocolParser.IncomingMessage.SetDifficulty -> {
                _currentDifficulty.value = msg.difficulty
                appendLog("RX", "Pool set difficulty: ${msg.difficulty}")
            }

            is StratumProtocolParser.IncomingMessage.Notify -> {
                if (msg.cleanJobs) {
                    activeJobIds.clear()
                }
                activeJobIds.add(msg.jobId)
                val ex1 = extranonce1
                if (ex1 != null) {
                    val job = StratumProtocolParser.toMiningJob(
                        notify = msg,
                        difficulty = _currentDifficulty.value,
                        extranonce1 = ex1,
                        extranonce2Size = extranonce2Size
                    )
                    _currentJob.value = job
                    appendLog(
                        "RX",
                        "New job ${msg.jobId} diff=${job.difficulty} clean=${msg.cleanJobs} nBits=${msg.nBits}"
                    )
                }
            }

            is StratumProtocolParser.IncomingMessage.Invalid -> {
                appendLog("ERR", "Ignored invalid Stratum message: ${msg.reason}")
            }

            is StratumProtocolParser.IncomingMessage.Unknown -> {
                appendLog("RX", "Notice: ${msg.method ?: "rpc#${msg.id}"}")
            }
        }
    }

    private suspend fun sendLine(line: String) {
        writeMutex.withLock {
            val w = writer ?: throw IllegalStateException("Stratum socket not ready")
            w.write(line)
            w.write("\n")
            w.flush()
        }
    }

    private fun disconnectInternal(resetReconnectCount: Boolean) {
        userWantsConnection.set(false)
        workerRef.incrementAndGet()
        connectionLoopJob?.cancel()
        connectionLoopJob = null
        closeSocketQuietly()
        authorized = false
        extranonce1 = null
        activeJobIds.clear()
        pendingSubmits.clear()
        _currentJob.value = null
        _status.value = MiningStatus.DISCONNECTED
        if (resetReconnectCount) {
            _reconnectCount.value = 0
        }
    }

    private fun closeSocketQuietly() {
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        writer = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    fun appendLog(direction: String, message: String) {
        val entry = ProtocolLogEntry(
            id = logSeq.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            message = message
        )
        val current = _logs.value
        val updated = if (current.size >= 200) current.drop(current.size - 199) + entry else current + entry
        _logs.value = updated
    }
}
