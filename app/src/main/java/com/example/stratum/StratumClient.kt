package com.example.stratum

import com.example.mining.BitcoinBlockHeader
import com.example.mining.FoundShare
import com.example.mining.MiningJob
import com.example.mining.MiningStatus
import com.example.mining.ProtocolLogEntry
import com.example.mining.ShareSubmitResult
import java.io.BufferedWriter
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLException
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
import kotlinx.coroutines.flow.update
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
 * Modular Stratum V1 network client supporting TCP and verified TLS (with SNI, certificate, and
 * hostname checks), reliable newline-delimited JSON-RPC framing, strict staged handshake logging,
 * per-session extranonce isolation, automatic exponential-backoff reconnection, RTT latency
 * tracking, and real share submission.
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
    private val sessionRpcId = AtomicLong(1L)
    private val connectionEpoch = AtomicLong(0L)
    private val sessionEpoch = AtomicLong(0L)
    private val userWantsConnection = AtomicBoolean(false)
    private val writeMutex = Mutex()
    private val lifecycleLock = Any()
    private val activeJobIds = ConcurrentHashMap.newKeySet<String>()
    private val pendingSubmits = ConcurrentHashMap<Long, Pair<FoundShare, Long>>()
    private val authId = AtomicLong(-1L)
    private val subscribeId = AtomicLong(-1L)
    private val subscribeSentAtMs = AtomicLong(0L)
    private val authSentAtMs = AtomicLong(0L)
    private val connectGuard = AtomicInteger(0)

    @Volatile
    private var endpoint: StratumEndpoint? = null

    @Volatile
    private var inFlightSocket: Socket? = null

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var writer: BufferedWriter? = null

    @Volatile
    private var subscribed: Boolean = false

    @Volatile
    private var authorized: Boolean = false

    @Volatile
    private var extranonce1: String? = null

    @Volatile
    private var extranonce2Size: Int = 4

    @Volatile
    private var pendingNotifyBeforeAuth: StratumProtocolParser.IncomingMessage.Notify? = null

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

        // Atomically supersede any previous connection attempt so only one runs at a time.
        val connEpoch: Long
        val guardToken: Int
        val socketsToClose: Triple<Socket?, Socket?, BufferedWriter?>
        val jobToCancel: Job?
        synchronized(lifecycleLock) {
            userWantsConnection.set(false)
            connEpoch = connectionEpoch.incrementAndGet()
            sessionEpoch.incrementAndGet()
            guardToken = connectGuard.incrementAndGet()
            jobToCancel = connectionLoopJob
            connectionLoopJob = null
            socketsToClose = Triple(inFlightSocket, socket, writer)
            inFlightSocket = null
            socket = null
            writer = null
            resetSessionState(clearJob = true)
            _reconnectCount.value = 0
            endpoint = config.copy(host = cleanHost)
            userWantsConnection.set(true)
            _lastError.value = null
            _status.value = MiningStatus.AUTHENTICATING

            connectionLoopJob = scope.launch(Dispatchers.IO) {
                var backoffMs = 2_000L
                while (
                    isActive &&
                    userWantsConnection.get() &&
                    connectionEpoch.get() == connEpoch &&
                    connectGuard.get() == guardToken
                ) {
                    val target = endpoint ?: break
                    val thisSessionEpoch = sessionEpoch.incrementAndGet()
                    var sessionEstablishedCleanly = false
                    try {
                        _status.value = if (_reconnectCount.value > 0) {
                            MiningStatus.RECONNECTING
                        } else {
                            MiningStatus.AUTHENTICATING
                        }
                        if (_reconnectCount.value > 0) {
                            appendLog("SYS", "RECONNECTING epoch=$connEpoch session=$thisSessionEpoch to ${target.host}:${target.port} (TLS=${target.useTls}, attempt=${_reconnectCount.value}, build=$CLIENT_BUILD_MARKER)")
                        } else {
                            appendLog("SYS", "CONNECT_START epoch=$connEpoch session=$thisSessionEpoch ${target.host}:${target.port} (TLS=${target.useTls}, build=$CLIENT_BUILD_MARKER)")
                        }

                        sessionEstablishedCleanly = openAndRunSession(target, connEpoch, thisSessionEpoch)
                        if (sessionEstablishedCleanly) {
                            backoffMs = 2_000L
                        }
                    } catch (e: SocketTimeoutException) {
                        val activeDisconnect = !userWantsConnection.get() || connectionEpoch.get() != connEpoch
                        if (!activeDisconnect) {
                            val msg = "Read/connect timeout: ${e.message ?: "no data received within ${readTimeoutMs / 1000}s"}"
                            _lastError.value = msg
                            appendLog("ERR", "CONNECTION_CLOSED epoch=$connEpoch $msg")
                        }
                    } catch (e: SSLException) {
                        val activeDisconnect = !userWantsConnection.get() || connectionEpoch.get() != connEpoch
                        if (!activeDisconnect) {
                            val msg = "TLS error: ${e.message ?: e.javaClass.simpleName}"
                            _lastError.value = msg
                            appendLog("ERR", "CONNECTION_CLOSED epoch=$connEpoch $msg")
                        }
                    } catch (e: Exception) {
                        val activeDisconnect = !userWantsConnection.get() || connectionEpoch.get() != connEpoch
                        if (!activeDisconnect) {
                            val msg = e.message ?: e.javaClass.simpleName
                            _lastError.value = "Pool connection error: $msg"
                            appendLog("ERR", "CONNECTION_CLOSED epoch=$connEpoch error: $msg")
                        }
                    } finally {
                        if (connectionEpoch.get() == connEpoch) {
                            val wasAuthorized = authorized
                            resetSessionState(clearJob = true)
                            closeSocketQuietly(connEpoch)
                            if (wasAuthorized && userWantsConnection.get()) {
                                appendLog("SYS", "CONNECTION_CLOSED session=$thisSessionEpoch ended; stale jobs cleared.")
                            }
                        } else {
                            appendLog("SYS", "STALE_SESSION_CLEANED epoch=$connEpoch session=$thisSessionEpoch")
                        }
                    }

                    if (userWantsConnection.get() && connectionEpoch.get() == connEpoch && isActive) {
                        _reconnectCount.value += 1
                        _status.value = MiningStatus.RECONNECTING
                        appendLog("SYS", "RECONNECTING in ${backoffMs / 1000}s (backoff)...")
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    }
                }
            }
        }
        // Cancel previous loop and close superseded sockets outside the lock to prevent stalls.
        jobToCancel?.cancel()
        closeQuietly(socketsToClose.first, null)
        closeQuietly(socketsToClose.second, socketsToClose.third)
    }

    fun disconnect() {
        val hadActive = synchronized(lifecycleLock) {
            userWantsConnection.get() || inFlightSocket != null || isSocketWritable()
        }
        disconnectInternal(resetReconnectCount = false)
        if (hadActive) {
            appendLog("SYS", "CONNECTION_CLOSED Disconnected by user.")
        }
    }

    fun submitShare(share: FoundShare) {
        val target = endpoint ?: return
        val currentEpoch = sessionEpoch.get()

        if (share.sessionEpoch != currentEpoch) {
            _shareResults.tryEmit(
                ShareSubmitResult(
                    share = share,
                    status = "STALE",
                    reason = "Share belonged to previous session ${share.sessionEpoch} (active=$currentEpoch)."
                )
            )
            appendLog("SYS", "Dropped stale share from previous session (job=${share.jobId}).")
            return
        }

        if (!authorized || !isSocketWritable()) {
            _shareResults.tryEmit(
                ShareSubmitResult(
                    share = share,
                    status = "STALE",
                    reason = "Socket closed or pool not authorized."
                )
            )
            appendLog("ERR", "Cannot submit share nonce=${share.nonceHex}: socket closed or not authorized.")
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
            appendLog("SYS", "Skipped stale share for invalidated job ${share.jobId}.")
            return
        }

        scope.launch(Dispatchers.IO) {
            if (!authorized || !isSocketWritable() || share.sessionEpoch != sessionEpoch.get()) {
                appendLog("SYS", "Aborted share send for job=${share.jobId}: connection state changed.")
                return@launch
            }
            val id = sessionRpcId.getAndIncrement()
            val payload = StratumProtocolParser.buildSubmit(
                id = id,
                worker = target.worker,
                jobId = share.jobId,
                extranonce2 = share.extranonce2,
                nTime = share.nTime,
                nonceHex = share.nonceHex
            )
            pendingSubmits[id] = share to System.currentTimeMillis()
            try {
                sendLine(payload)
                appendLog(
                    "TX",
                    "SHARE_SUBMITTED id=$id job=${share.jobId} ex2=${share.extranonce2} nonce=${share.nonceHex} diff=${share.difficulty} actualDiff=${String.format("%.4f", share.actualShareDiff)}"
                )
            } catch (e: IOException) {
                pendingSubmits.remove(id)
                appendLog("ERR", "SHARE_SUBMITTED failed (socket closed): ${e.message ?: e.javaClass.simpleName}")
            } catch (e: IllegalStateException) {
                pendingSubmits.remove(id)
                appendLog("ERR", "SHARE_SUBMITTED aborted: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private suspend fun openAndRunSession(
        target: StratumEndpoint,
        connEpoch: Long,
        thisSessionEpoch: Long
    ): Boolean {
        resetSessionState(clearJob = true)
        sessionRpcId.set(1L)

        val rawSocket = Socket().apply {
            tcpNoDelay = true
            keepAlive = true
        }
        if (!registerInFlightSocket(rawSocket, connEpoch, thisSessionEpoch)) {
            closeQuietly(rawSocket, null)
            appendLog("SYS", "STALE_SESSION_IGNORED epoch=$connEpoch before TCP connect")
            return false
        }

        var localSocket: Socket = rawSocket
        var localWriter: BufferedWriter? = null
        try {
            rawSocket.connect(InetSocketAddress(target.host, target.port), connectTimeoutMs)
            rawSocket.soTimeout = readTimeoutMs
            if (!isEpochActive(connEpoch, thisSessionEpoch)) {
                appendLog("SYS", "STALE_SESSION_IGNORED epoch=$connEpoch after TCP connect")
                return false
            }

            val finalSocket: Socket = if (target.useTls) {
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val sslSocket = sslFactory.createSocket(rawSocket, target.host, target.port, true) as SSLSocket
                sslSocket.soTimeout = readTimeoutMs
                localSocket = sslSocket
                if (!replaceInFlightSocket(rawSocket, sslSocket, connEpoch, thisSessionEpoch)) {
                    appendLog("SYS", "STALE_SESSION_IGNORED epoch=$connEpoch before TLS handshake")
                    return false
                }
                val sslParams = sslSocket.sslParameters
                sslParams.endpointIdentificationAlgorithm = "HTTPS"
                if (!isIpLiteral(target.host)) {
                    try {
                        sslParams.serverNames = listOf(SNIHostName(target.host))
                    } catch (_: IllegalArgumentException) {
                        // Proceed with default hostname verification if SNI hostname syntax rejected
                    }
                }
                sslSocket.sslParameters = sslParams
                sslSocket.startHandshake()

                if (!isEpochActive(connEpoch, thisSessionEpoch)) {
                    appendLog("SYS", "STALE_SESSION_IGNORED epoch=$connEpoch after TLS handshake")
                    return false
                }

                val hostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
                if (!hostnameVerifier.verify(target.host, sslSocket.session)) {
                    throw SecurityException("TLS hostname verification failed for ${target.host}")
                }
                val certSummary = try {
                    val leaf = sslSocket.session.peerCertificates.firstOrNull() as? X509Certificate
                    leaf?.subjectX500Principal?.name?.take(80) ?: "verified"
                } catch (_: Exception) {
                    "verified"
                }
                appendLog(
                    "SYS",
                    "TLS_CONNECTED epoch=$connEpoch ${target.host}:${target.port} protocol=${sslSocket.session.protocol} cipher=${sslSocket.session.cipherSuite} cert='$certSummary' build=$CLIENT_BUILD_MARKER"
                )
                sslSocket
            } else {
                appendLog("SYS", "TCP_CONNECTED epoch=$connEpoch ${target.host}:${target.port} build=$CLIENT_BUILD_MARKER")
                rawSocket
            }

            val outWriter = BufferedWriter(OutputStreamWriter(finalSocket.getOutputStream(), StandardCharsets.UTF_8))
            localWriter = outWriter
            if (!promoteInFlightSocket(finalSocket, outWriter, connEpoch, thisSessionEpoch)) {
                appendLog("SYS", "STALE_SESSION_IGNORED epoch=$connEpoch before stream promotion")
                return false
            }

            val framer = StratumLineFramer(finalSocket.getInputStream())

            _status.value = MiningStatus.AUTHENTICATING
            val subId = sessionRpcId.getAndIncrement()
            subscribeId.set(subId)
            subscribeSentAtMs.set(System.currentTimeMillis())
            sendLine(StratumProtocolParser.buildSubscribe(subId))
            appendLog("TX", "SUBSCRIBE_SENT epoch=$connEpoch id=$subId method=mining.subscribe")

            var wasHealthy = false
            while (isEpochActive(connEpoch, thisSessionEpoch) && !finalSocket.isClosed) {
                val line = framer.readLine() ?: run {
                    if (isEpochActive(connEpoch, thisSessionEpoch)) {
                        appendLog("SYS", "CONNECTION_CLOSED epoch=$connEpoch Remote pool closed the connection (EOF).")
                    }
                    break
                }
                if (line.isNotBlank() && isEpochActive(connEpoch, thisSessionEpoch)) {
                    handleIncomingLine(line, target, connEpoch, thisSessionEpoch)
                    if (authorized) {
                        wasHealthy = true
                    }
                }
            }

            return wasHealthy
        } finally {
            clearInFlightIfSame(localSocket)
            closeQuietly(localSocket, localWriter)
        }
    }

    private suspend fun handleIncomingLine(
        line: String,
        target: StratumEndpoint,
        connEpoch: Long,
        thisSessionEpoch: Long
    ) {
        if (!isEpochActive(connEpoch, thisSessionEpoch)) {
            return
        }
        val redactions = buildList {
            if (target.password.isNotEmpty() && target.password != "x") {
                add(target.password)
            }
        }
        val currentSubscribeId = if (!subscribed) subscribeId.get() else null

        // Always record the raw (redacted) subscribe response before strict validation so
        // field-level issues are immediately visible without hiding server output.
        val peekedId = if (currentSubscribeId != null) StratumProtocolParser.peekRpcId(line) else null
        if (currentSubscribeId != null && peekedId == currentSubscribeId) {
            appendLog(
                "RX",
                "SUBSCRIBE_RESPONSE_RECEIVED epoch=$connEpoch id=$peekedId raw=${StratumProtocolParser.sanitizeForLog(line, maxChars = 512, sensitiveValues = redactions)}"
            )
        }

        val msg = StratumProtocolParser.parseLine(line, currentSubscribeId, redactions)
        if (!isEpochActive(connEpoch, thisSessionEpoch)) {
            return
        }
        when (msg) {
            is StratumProtocolParser.IncomingMessage.SubscribeResponse -> {
                val rtt = (System.currentTimeMillis() - subscribeSentAtMs.get()).coerceAtLeast(1L)
                _latencyMs.value = rtt
                subscribed = true
                extranonce1 = msg.extranonce1
                extranonce2Size = msg.extranonce2Size

                appendLog(
                    "RX",
                    "SUBSCRIBE_SUCCESS id=${msg.id} (${rtt}ms) subs=${msg.subscriptions.joinToString(",").ifEmpty { "none" }}"
                )
                val padNote = if (msg.paddedOddLength) " (left-padded odd hex length)" else ""
                appendLog(
                    "RX",
                    "EXTRANONCE_VALIDATED value=${msg.extranonce1} (${msg.extranonce1.length / 2}B)$padNote extranonce2_size=${msg.extranonce2Size}"
                )

                val aId = sessionRpcId.getAndIncrement()
                authId.set(aId)
                authSentAtMs.set(System.currentTimeMillis())
                sendLine(StratumProtocolParser.buildAuthorize(aId, target.worker, target.password))
                // Never log passwords or raw authorize payloads.
                appendLog("TX", "AUTHORIZE_SENT id=$aId worker=${target.worker}")
            }

            is StratumProtocolParser.IncomingMessage.BooleanResponse -> {
                when (msg.id) {
                    subscribeId.get() -> {
                        val err = msg.errorMessage ?: "Pool rejected mining.subscribe."
                        _lastError.value = "Subscribe failed: $err"
                        appendLog("ERR", "SUBSCRIBE_FAILED epoch=$connEpoch id=${msg.id}: $err raw=${msg.raw}")
                        userWantsConnection.set(false)
                        _status.value = MiningStatus.DISCONNECTED
                        closeSocketQuietly(connEpoch)
                    }

                    authId.get() -> {
                        val rtt = (System.currentTimeMillis() - authSentAtMs.get()).coerceAtLeast(1L)
                        _latencyMs.value = rtt
                        if (msg.result) {
                            authorized = true
                            _status.value = MiningStatus.CONNECTED
                            _lastError.value = null
                            appendLog("RX", "AUTHORIZE_SUCCESS id=${msg.id} (${rtt}ms) worker=${target.worker} raw=${msg.raw}")

                            // Process any mining.notify received right after subscribe before authorize returned.
                            val queuedNotify = pendingNotifyBeforeAuth
                            pendingNotifyBeforeAuth = null
                            if (queuedNotify != null) {
                                publishJob(queuedNotify, thisSessionEpoch)
                            }
                        } else {
                            val err = msg.errorMessage ?: "Pool rejected worker credentials."
                            _lastError.value = "Auth failed: $err"
                            appendLog("ERR", "AUTHORIZE_FAILED id=${msg.id}: $err raw=${msg.raw}")
                            userWantsConnection.set(false)
                            _status.value = MiningStatus.DISCONNECTED
                            closeSocketQuietly(connEpoch)
                        }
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
                                appendLog(
                                    "RX",
                                    "SHARE_ACCEPTED id=${msg.id} job=${share.jobId} nonce=${share.nonceHex} (${rtt}ms) raw=${msg.raw}"
                                )
                            } else {
                                val reason = msg.errorMessage ?: "Rejected by pool"
                                val isStale = reason.contains("stale", ignoreCase = true) ||
                                    reason.contains("job not found", ignoreCase = true) ||
                                    reason.contains("unknown job", ignoreCase = true)
                                _shareResults.tryEmit(
                                    ShareSubmitResult(
                                        share = share,
                                        status = if (isStale) "STALE" else "REJECTED",
                                        reason = reason,
                                        latencyMs = rtt
                                    )
                                )
                                appendLog(
                                    "ERR",
                                    "${if (isStale) "SHARE_STALE" else "SHARE_REJECTED"} id=${msg.id} job=${share.jobId}: $reason raw=${msg.raw}"
                                )
                            }
                        } else {
                            appendLog("RX", "Response id=${msg.id} result=${msg.result} raw=${msg.raw}")
                        }
                    }
                }
            }

            is StratumProtocolParser.IncomingMessage.SetDifficulty -> {
                _currentDifficulty.value = msg.difficulty
                appendLog("RX", "Pool set difficulty: ${msg.difficulty}")
            }

            is StratumProtocolParser.IncomingMessage.SetExtranonce -> {
                extranonce1 = msg.extranonce1
                extranonce2Size = msg.extranonce2Size
                val padNote = if (msg.paddedOddLength) " (left-padded odd hex length)" else ""
                appendLog(
                    "RX",
                    "EXTRANONCE_VALIDATED (updated) value=${msg.extranonce1} (${msg.extranonce1.length / 2}B)$padNote extranonce2_size=${msg.extranonce2Size}"
                )
            }

            is StratumProtocolParser.IncomingMessage.ServerRequest -> {
                val reply = when (msg.method) {
                    "mining.ping" -> StratumProtocolParser.buildResultResponse(msg.id, "\"pong\"")
                    "client.get_version" -> StratumProtocolParser.buildResultResponse(
                        msg.id,
                        "\"${StratumProtocolParser.USER_AGENT}\""
                    )
                    else -> null
                }
                if (reply != null) {
                    try {
                        sendLine(reply)
                        appendLog("TX", "Replied to ${msg.method} (id=${msg.id})")
                    } catch (e: Exception) {
                        appendLog("ERR", "Failed replying to ${msg.method}: ${e.message}")
                    }
                }
            }

            is StratumProtocolParser.IncomingMessage.ShowMessage -> {
                appendLog("RX", "POOL_MESSAGE ${msg.message}")
            }

            is StratumProtocolParser.IncomingMessage.Notify -> {
                if (!subscribed || !authorized) {
                    // Hold the latest valid notify until handshake finishes; do not mine unauthenticated.
                    if (msg.cleanJobs) {
                        activeJobIds.clear()
                    }
                    activeJobIds.add(msg.jobId)
                    pendingNotifyBeforeAuth = msg
                    appendLog("RX", "MINING_JOB_RECEIVED (queued awaiting auth) job=${msg.jobId} clean=${msg.cleanJobs}")
                } else {
                    publishJob(msg, thisSessionEpoch)
                }
            }

            is StratumProtocolParser.IncomingMessage.Invalid -> {
                if (currentSubscribeId != null && msg.matchedId == currentSubscribeId) {
                    _lastError.value = "Subscribe parse error: ${msg.reason}"
                    appendLog(
                        "ERR",
                        "SUBSCRIBE_PARSE_FAILED epoch=$connEpoch id=${msg.matchedId}: ${msg.reason}${if (msg.raw.isNotEmpty()) " | raw=${msg.raw}" else ""}"
                    )
                    // Deterministic parse failure: stop reconnecting endlessly so the real error stays visible.
                    userWantsConnection.set(false)
                    _status.value = MiningStatus.DISCONNECTED
                    closeSocketQuietly(connEpoch)
                } else {
                    appendLog(
                        "ERR",
                        "Ignored invalid Stratum message: ${msg.reason}${if (msg.raw.isNotEmpty()) " | raw=${msg.raw}" else ""}"
                    )
                }
            }

            is StratumProtocolParser.IncomingMessage.Unknown -> {
                appendLog("RX", "Notice: ${msg.method ?: "rpc#${msg.id}"} raw=${msg.raw}")
            }
        }
    }

    private fun publishJob(notify: StratumProtocolParser.IncomingMessage.Notify, thisSessionEpoch: Long) {
        val ex1 = extranonce1 ?: run {
            appendLog("ERR", "Cannot activate job ${notify.jobId}: extranonce1 not yet assigned.")
            return
        }
        if (notify.cleanJobs) {
            activeJobIds.clear()
        }
        val job = StratumProtocolParser.toMiningJob(
            notify = notify,
            difficulty = _currentDifficulty.value,
            extranonce1 = ex1,
            extranonce2Size = extranonce2Size,
            sessionEpoch = thisSessionEpoch
        )
        val validationError = BitcoinBlockHeader.validateJob(job)
        if (validationError != null) {
            appendLog("ERR", "Rejected invalid mining job ${notify.jobId}: $validationError")
            return
        }
        activeJobIds.add(job.jobId)
        _currentJob.value = job
        appendLog(
            "RX",
            "MINING_JOB_RECEIVED job=${job.jobId} diff=${job.difficulty} clean=${job.cleanJobs} nBits=${job.nBits} branches=${job.merkleBranch.size} ex1=${job.extranonce1}"
        )
    }

    private suspend fun sendLine(line: String) {
        writeMutex.withLock {
            val s = socket
            val w = writer
            if (s == null || w == null || s.isClosed || s.isOutputShutdown) {
                throw IllegalStateException("Stratum socket not ready")
            }
            w.write(line)
            w.write("\n")
            w.flush()
        }
    }

    private fun isSocketWritable(): Boolean {
        val s = socket ?: return false
        return s.isConnected && !s.isClosed && !s.isOutputShutdown
    }

    private fun isIpLiteral(host: String): Boolean {
        val h = host.trim()
        if (h.contains(":")) return true // IPv6 literal
        val parts = h.split(".")
        return parts.size == 4 && parts.all { part ->
            val n = part.toIntOrNull()
            n != null && n in 0..255
        }
    }

    private fun resetSessionState(clearJob: Boolean) {
        subscribed = false
        authorized = false
        extranonce1 = null
        extranonce2Size = 4
        pendingNotifyBeforeAuth = null
        subscribeId.set(-1L)
        authId.set(-1L)
        activeJobIds.clear()
        pendingSubmits.clear()
        if (clearJob) {
            _currentJob.value = null
        }
    }

    private fun isEpochActive(connEpoch: Long, thisSessionEpoch: Long): Boolean {
        return userWantsConnection.get() &&
            connectionEpoch.get() == connEpoch &&
            sessionEpoch.get() == thisSessionEpoch
    }

    private fun registerInFlightSocket(candidate: Socket, connEpoch: Long, thisSessionEpoch: Long): Boolean {
        return synchronized(lifecycleLock) {
            if (!isEpochActive(connEpoch, thisSessionEpoch)) {
                false
            } else {
                inFlightSocket = candidate
                true
            }
        }
    }

    private fun replaceInFlightSocket(oldSocket: Socket, newSocket: Socket, connEpoch: Long, thisSessionEpoch: Long): Boolean {
        return synchronized(lifecycleLock) {
            if (!isEpochActive(connEpoch, thisSessionEpoch)) {
                false
            } else {
                if (inFlightSocket === oldSocket) {
                    inFlightSocket = newSocket
                }
                true
            }
        }
    }

    private fun promoteInFlightSocket(
        readySocket: Socket,
        readyWriter: BufferedWriter,
        connEpoch: Long,
        thisSessionEpoch: Long
    ): Boolean {
        return synchronized(lifecycleLock) {
            if (!isEpochActive(connEpoch, thisSessionEpoch)) {
                false
            } else {
                if (inFlightSocket === readySocket) {
                    inFlightSocket = null
                }
                socket = readySocket
                writer = readyWriter
                true
            }
        }
    }

    private fun clearInFlightIfSame(target: Socket) {
        synchronized(lifecycleLock) {
            if (inFlightSocket === target) {
                inFlightSocket = null
            }
        }
    }

    private fun disconnectInternal(resetReconnectCount: Boolean) {
        val jobToCancel: Job?
        val socketsToClose: Triple<Socket?, Socket?, BufferedWriter?>
        synchronized(lifecycleLock) {
            userWantsConnection.set(false)
            connectionEpoch.incrementAndGet()
            sessionEpoch.incrementAndGet()
            jobToCancel = connectionLoopJob
            connectionLoopJob = null
            socketsToClose = Triple(inFlightSocket, socket, writer)
            inFlightSocket = null
            socket = null
            writer = null
            resetSessionState(clearJob = true)
            _status.value = MiningStatus.DISCONNECTED
            if (resetReconnectCount) {
                _reconnectCount.value = 0
            }
        }
        jobToCancel?.cancel()
        closeQuietly(socketsToClose.first, null)
        closeQuietly(socketsToClose.second, socketsToClose.third)
    }

    private fun closeSocketQuietly(expectedEpoch: Long) {
        val socketsToClose: Triple<Socket?, Socket?, BufferedWriter?> = synchronized(lifecycleLock) {
            if (connectionEpoch.get() != expectedEpoch) {
                Triple(null, null, null)
            } else {
                val snap = Triple(inFlightSocket, socket, writer)
                inFlightSocket = null
                socket = null
                writer = null
                snap
            }
        }
        closeQuietly(socketsToClose.first, null)
        closeQuietly(socketsToClose.second, socketsToClose.third)
    }

    private fun closeQuietly(s: Socket?, w: BufferedWriter?) {
        try {
            s?.close()
        } catch (_: Exception) {
        }
        try {
            w?.close()
        } catch (_: Exception) {
        }
    }

    fun appendLog(direction: String, message: String) {
        val entry = ProtocolLogEntry(
            id = logSeq.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            message = message
        )
        _logs.update { current ->
            if (current.size >= 250) current.drop(current.size - 249) + entry else current + entry
        }
    }

    companion object {
        const val CLIENT_BUILD_MARKER = "stratum-lifecycle-v2"
    }
}
