package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppSettingsEntity
import com.example.data.EarningsRecordEntity
import com.example.data.HashrateSampleEntity
import com.example.data.MiningSessionEntity
import com.example.data.PayoutRecordEntity
import com.example.data.PoolConfigEntity
import com.example.data.SatoshiMinerDatabase
import com.example.data.SatoshiMinerRepository
import com.example.data.ShareRecordEntity
import com.example.hardware.DeviceMonitor
import com.example.hardware.HardwareSnapshot
import com.example.mining.FoundShare
import com.example.mining.MiningForegroundService
import com.example.mining.MiningStatus
import com.example.mining.ProtocolLogEntry
import com.example.mining.SelfTestResult
import com.example.mining.Sha256dHasher
import com.example.mining.Sha256dMiningEngine
import com.example.network.MempoolVerifier
import com.example.security.SecureCredentialStore
import com.example.stratum.StratumClient
import com.example.stratum.StratumEndpoint
import com.example.wallet.AddressValidationResult
import com.example.wallet.BitcoinAddressValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class SatoshiMinerUiState(
    val miningStatus: MiningStatus = MiningStatus.DISCONNECTED,
    val isMiningRequested: Boolean = false,
    val currentHashrateHs: Double = 0.0,
    val averageHashrateHs: Double = 0.0,
    val peakHashrateHs: Double = 0.0,
    val totalHashesSession: Long = 0L,
    val currentDifficulty: Double = 1.0,
    val activeJobId: String? = null,
    val acceptedShares: Int = 0,
    val rejectedShares: Int = 0,
    val staleShares: Int = 0,
    val lastAcceptedShareMs: Long? = null,
    val latencyMs: Long? = null,
    val reconnectCount: Int = 0,
    val lastError: String? = null,
    val userMessage: String? = null,
    val hardware: HardwareSnapshot = HardwareSnapshot(
        cpuUsagePercent = 0f,
        cpuLabel = "App CPU",
        ramUsedMb = 0L,
        ramTotalMb = 0L,
        temperatureCelsius = null,
        thermalStatusLabel = "Nominal",
        isInternetConnected = false,
        networkTransportLabel = "Checking",
        isCharging = false,
        isScreenInteractive = true,
        availableCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    ),
    val settings: AppSettingsEntity = AppSettingsEntity(),
    val pools: List<PoolConfigEntity> = emptyList(),
    val activePool: PoolConfigEntity? = null,
    val sessions: List<MiningSessionEntity> = emptyList(),
    val recentShares: List<ShareRecordEntity> = emptyList(),
    val hashrateSamples: List<HashrateSampleEntity> = emptyList(),
    val earnings: List<EarningsRecordEntity> = emptyList(),
    val pendingSats: Long = 0L,
    val withdrawableSats: Long = 0L,
    val confirmedPaidSats: Long = 0L,
    val payouts: List<PayoutRecordEntity> = emptyList(),
    val logs: List<ProtocolLogEntry> = emptyList(),
    val selfTestResult: SelfTestResult? = null,
    val verifyingPayoutId: Long? = null,
    val onChainValidation: AddressValidationResult? = null,
    val lightningValidation: AddressValidationResult? = null
) {
    val totalEarnedSats: Long get() = pendingSats + withdrawableSats + confirmedPaidSats
    val currentSatoshiBalance: Long get() = pendingSats + withdrawableSats
}

class SatoshiMinerViewModel(application: Application) : AndroidViewModel(application) {

    private val database = SatoshiMinerDatabase.getInstance(application)
    private val credentialStore = SecureCredentialStore(application)
    private val repository = SatoshiMinerRepository(database, credentialStore)
    private val deviceMonitor = DeviceMonitor(application)
    private val mempoolVerifier = MempoolVerifier()
    private val stratumClient = StratumClient(viewModelScope)

    private val _liveState = MutableStateFlow(SatoshiMinerUiState())
    private val _uiState = MutableStateFlow(SatoshiMinerUiState())
    val uiState: StateFlow<SatoshiMinerUiState> = _uiState.asStateFlow()

    @Volatile
    private var currentSessionId: Long? = null

    @Volatile
    private var sessionAccepted = 0

    @Volatile
    private var sessionRejected = 0

    @Volatile
    private var sessionStale = 0

    @Volatile
    private var sessionPeakHs = 0.0

    @Volatile
    private var lastSampleDbWriteMs = 0L

    @Volatile
    private var pendingConnectJob: Job? = null

    private val miningEngine = Sha256dMiningEngine(
        onShareFound = { share: FoundShare ->
            stratumClient.submitShare(share)
        },
        onEngineError = { message ->
            stratumClient.appendLog("ERR", message)
            _liveState.update { it.copy(lastError = message) }
        },
        onHashingStarted = { job ->
            stratumClient.appendLog(
                "SYS",
                "HASHING_STARTED job=${job.jobId} diff=${job.difficulty} threads=${_liveState.value.settings.threadCount} cpu=${_liveState.value.settings.cpuLimitPercent}%"
            )
        }
    )

    val poolsFlow = repository.pools.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        MiningForegroundService.onStopRequested = {
            viewModelScope.launch { stopMining("Stopped from notification") }
        }

        // Observe Room database flows reactively
        viewModelScope.launch {
            combine(
                repository.pools,
                repository.settings,
                repository.acceptedSharesCount,
                repository.rejectedSharesCount,
                repository.staleSharesCount
            ) { pools, settings, accepted, rejected, stale ->
                val resolvedSettings = settings ?: AppSettingsEntity()
                val activePool = pools.firstOrNull { it.id == resolvedSettings.activePoolId }
                    ?: pools.firstOrNull()
                Triple(pools, resolvedSettings to activePool, Triple(accepted, rejected, stale))
            }.collect { (pools, pair, counts) ->
                val (settings, activePool) = pair
                miningEngine.configure(settings.threadCount, settings.cpuLimitPercent)
                _liveState.update { state ->
                    state.copy(
                        pools = pools,
                        settings = settings,
                        activePool = activePool,
                        acceptedShares = counts.first,
                        rejectedShares = counts.second,
                        staleShares = counts.third,
                        onChainValidation = if (settings.onChainAddress.isNotBlank()) {
                            BitcoinAddressValidator.validateOnChain(settings.onChainAddress)
                        } else null,
                        lightningValidation = if (settings.lightningDestination.isNotBlank()) {
                            BitcoinAddressValidator.validateLightning(settings.lightningDestination)
                        } else null
                    )
                }
            }
        }

        viewModelScope.launch {
            repository.lastAcceptedShareMs.collect { ts ->
                _liveState.update { it.copy(lastAcceptedShareMs = ts) }
            }
        }
        viewModelScope.launch {
            repository.sessions.collect { list ->
                _liveState.update { it.copy(sessions = list) }
            }
        }
        viewModelScope.launch {
            repository.shares.collect { list ->
                _liveState.update { it.copy(recentShares = list) }
            }
        }
        viewModelScope.launch {
            repository.hashrateSamples.collect { list ->
                _liveState.update { it.copy(hashrateSamples = list.reversed()) }
            }
        }
        viewModelScope.launch {
            combine(
                repository.earnings,
                repository.pendingSats,
                repository.withdrawableSats,
                repository.confirmedPaidSats,
                repository.payouts
            ) { earnings, pending, withdrawable, paid, payouts ->
                arrayOf(earnings, pending, withdrawable, paid, payouts)
            }.collect { arr ->
                @Suppress("UNCHECKED_CAST")
                _liveState.update {
                    it.copy(
                        earnings = arr[0] as List<EarningsRecordEntity>,
                        pendingSats = arr[1] as Long,
                        withdrawableSats = arr[2] as Long,
                        confirmedPaidSats = arr[3] as Long,
                        payouts = arr[4] as List<PayoutRecordEntity>
                    )
                }
            }
        }

        // Observe Stratum client state
        viewModelScope.launch {
            stratumClient.status.collect { poolStatus ->
                _liveState.update { state ->
                    val resolvedStatus = resolveEffectiveStatus(poolStatus, state)
                    state.copy(miningStatus = resolvedStatus)
                }
                if (poolStatus == MiningStatus.CONNECTED) {
                    val activePool = _liveState.value.activePool
                    if (activePool != null) {
                        repository.markPoolConnected(activePool.id)
                    }
                    if (_liveState.value.isMiningRequested && _liveState.value.settings.autoResumeOnReconnect) {
                        if (!miningEngine.isRunning && miningEngine.hasActiveJob) {
                            miningEngine.start()
                        }
                    }
                } else {
                    miningEngine.clearJob()
                }
            }
        }
        viewModelScope.launch {
            stratumClient.currentJob.collect { job ->
                if (job != null) {
                    miningEngine.updateJob(job)
                    if (_liveState.value.isMiningRequested &&
                        stratumClient.status.value == MiningStatus.CONNECTED &&
                        !miningEngine.isRunning
                    ) {
                        miningEngine.start()
                    }
                } else {
                    miningEngine.clearJob()
                }
                _liveState.update {
                    it.copy(
                        activeJobId = job?.jobId,
                        currentDifficulty = job?.difficulty ?: it.currentDifficulty
                    )
                }
            }
        }
        viewModelScope.launch {
            stratumClient.currentDifficulty.collect { diff ->
                _liveState.update { it.copy(currentDifficulty = diff) }
            }
        }
        viewModelScope.launch {
            stratumClient.latencyMs.collect { lat ->
                _liveState.update { it.copy(latencyMs = lat) }
            }
        }
        viewModelScope.launch {
            stratumClient.reconnectCount.collect { count ->
                _liveState.update { it.copy(reconnectCount = count) }
            }
        }
        viewModelScope.launch {
            stratumClient.lastError.collect { err ->
                _liveState.update { it.copy(lastError = err) }
            }
        }
        viewModelScope.launch {
            stratumClient.logs.collect { logs ->
                _liveState.update { it.copy(logs = logs) }
            }
        }

        // Persist real share responses from pool
        viewModelScope.launch {
            stratumClient.shareResults.collect { result ->
                when (result.status) {
                    "ACCEPTED" -> sessionAccepted++
                    "REJECTED" -> sessionRejected++
                    "STALE" -> sessionStale++
                }
                repository.recordShare(
                    ShareRecordEntity(
                        sessionId = currentSessionId ?: 0L,
                        poolName = _liveState.value.activePool?.name ?: "Unknown Pool",
                        jobId = result.share.jobId,
                        nonceHex = result.share.nonceHex,
                        displayHashHex = result.share.displayHashHex,
                        poolDifficulty = result.share.difficulty,
                        actualDifficulty = result.share.actualShareDiff,
                        status = result.status,
                        reason = result.reason,
                        latencyMs = result.latencyMs
                    )
                )
            }
        }

        // Publish live state continuously to UI StateFlow
        viewModelScope.launch {
            _liveState.collect { _uiState.value = it }
        }

        // Telemetry polling loop (CPU, RAM, Temp, Hashrate, Thermal & Idle Guards)
        viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                val hw = deviceMonitor.sample()
                val curHs = if (miningEngine.isRunning && !miningEngine.isPaused) {
                    miningEngine.sampleCurrentHashrateHs()
                } else {
                    0.0
                }
                val avgHs = if (miningEngine.isRunning) miningEngine.getAverageHashrateHs() else 0.0
                if (curHs > sessionPeakHs) {
                    sessionPeakHs = curHs
                }

                val currentState = _liveState.value
                val shouldPauseThermal = currentState.isMiningRequested &&
                    hw.temperatureCelsius != null &&
                    hw.temperatureCelsius >= currentState.settings.thermalLimitCelsius
                val shouldPauseIdle = currentState.isMiningRequested &&
                    currentState.settings.idleOnlyMode &&
                    hw.isScreenInteractive
                val shouldPauseCharging = currentState.isMiningRequested &&
                    currentState.settings.chargingOnlyMode &&
                    !hw.isCharging

                val shouldPause = shouldPauseThermal || shouldPauseIdle || shouldPauseCharging
                if (miningEngine.isRunning) {
                    miningEngine.setPaused(shouldPause)
                }

                val poolStatus = stratumClient.status.value
                val effectiveStatus = when {
                    shouldPauseThermal -> MiningStatus.PAUSED_THERMAL
                    shouldPauseIdle -> MiningStatus.PAUSED_IDLE
                    shouldPauseCharging -> MiningStatus.PAUSED_IDLE
                    currentState.isMiningRequested &&
                        poolStatus == MiningStatus.CONNECTED &&
                        miningEngine.isRunning &&
                        miningEngine.hasActiveJob ->
                        MiningStatus.MINING_ACTIVE
                    else -> poolStatus
                }

                val totalHashes = miningEngine.getTotalHashes()
                _liveState.update {
                    it.copy(
                        hardware = hw,
                        miningStatus = effectiveStatus,
                        currentHashrateHs = curHs,
                        averageHashrateHs = avgHs,
                        peakHashrateHs = sessionPeakHs,
                        totalHashesSession = totalHashes
                    )
                }

                val nowMs = System.currentTimeMillis()
                val sessionId = currentSessionId
                if (sessionId != null && miningEngine.isRunning && nowMs - lastSampleDbWriteMs >= 5_000L) {
                    lastSampleDbWriteMs = nowMs
                    repository.recordHashrateSample(sessionId, curHs, hw.temperatureCelsius)
                    repository.updateSession(
                        sessionId = sessionId,
                        endedAtMs = null,
                        totalHashes = totalHashes,
                        accepted = sessionAccepted,
                        rejected = sessionRejected,
                        stale = sessionStale,
                        peakHs = sessionPeakHs,
                        avgHs = avgHs,
                        exitReason = "Active"
                    )
                }

                delay(2_000L)
            }
        }
    }

    private fun resolveEffectiveStatus(poolStatus: MiningStatus, state: SatoshiMinerUiState): MiningStatus {
        return if (state.isMiningRequested &&
            poolStatus == MiningStatus.CONNECTED &&
            miningEngine.isRunning &&
            !miningEngine.isPaused &&
            miningEngine.hasActiveJob
        ) {
            MiningStatus.MINING_ACTIVE
        } else {
            poolStatus
        }
    }

    fun startMining() {
        val state = _liveState.value
        val pool = state.activePool
        if (pool == null) {
            _liveState.update {
                it.copy(lastError = "Add and select a Stratum V1 pool on the Pool tab before mining.")
            }
            return
        }
        if (pool.workerUsername.isBlank()) {
            _liveState.update {
                it.copy(lastError = "Configure a worker username for '${pool.name}' before mining.")
            }
            return
        }
        if (!state.hardware.isInternetConnected) {
            stratumClient.appendLog("ERR", "Internet connection unavailable; waiting to connect...")
        }

        pendingConnectJob?.cancel()
        pendingConnectJob = viewModelScope.launch {
            sessionAccepted = 0
            sessionRejected = 0
            sessionStale = 0
            sessionPeakHs = 0.0
            lastSampleDbWriteMs = 0L

            val sessionId = repository.startSession(pool.id, pool.name)
            currentSessionId = sessionId

            miningEngine.configure(state.settings.threadCount, state.settings.cpuLimitPercent)
            miningEngine.clearJob()

            _liveState.update {
                it.copy(
                    isMiningRequested = true,
                    lastError = null,
                    userMessage = null
                )
            }

            if (state.settings.backgroundServiceEnabled) {
                try {
                    MiningForegroundService.start(
                        getApplication(),
                        "Mining on ${pool.name} (${state.settings.cpuLimitPercent}% CPU)"
                    )
                } catch (_: Exception) {
                    // Android 12+ may restrict FGS start in rare edge cases; foreground UI still runs.
                }
            }

            val password = repository.getPoolPassword(pool.id)
            stratumClient.connect(
                StratumEndpoint(
                    host = pool.host,
                    port = pool.port,
                    useTls = pool.useTls,
                    worker = pool.workerUsername,
                    password = password.ifEmpty { "x" }
                )
            )
        }
    }

    fun stopMining(reason: String = "Stopped by user") {
        pendingConnectJob?.cancel()
        pendingConnectJob = null
        val sessionId = currentSessionId
        val totalHashes = miningEngine.getTotalHashes()
        val avgHs = miningEngine.getAverageHashrateHs()
        val peakHs = sessionPeakHs

        miningEngine.stop()
        stratumClient.disconnect()
        MiningForegroundService.stop(getApplication())

        _liveState.update {
            it.copy(
                isMiningRequested = false,
                miningStatus = MiningStatus.DISCONNECTED,
                currentHashrateHs = 0.0,
                averageHashrateHs = 0.0
            )
        }

        if (sessionId != null) {
            currentSessionId = null
            viewModelScope.launch {
                repository.updateSession(
                    sessionId = sessionId,
                    endedAtMs = System.currentTimeMillis(),
                    totalHashes = totalHashes,
                    accepted = sessionAccepted,
                    rejected = sessionRejected,
                    stale = sessionStale,
                    peakHs = peakHs,
                    avgHs = avgHs,
                    exitReason = reason
                )
            }
        }
    }

    fun connectPoolOnly(pool: PoolConfigEntity) {
        pendingConnectJob?.cancel()
        pendingConnectJob = viewModelScope.launch {
            selectActivePool(pool.id)
            val password = repository.getPoolPassword(pool.id)
            stratumClient.connect(
                StratumEndpoint(
                    host = pool.host,
                    port = pool.port,
                    useTls = pool.useTls,
                    worker = pool.workerUsername,
                    password = password.ifEmpty { "x" }
                )
            )
        }
    }

    fun disconnectPool() {
        pendingConnectJob?.cancel()
        pendingConnectJob = null
        if (_liveState.value.isMiningRequested) {
            stopMining("Pool disconnected by user")
        } else {
            stratumClient.disconnect()
        }
    }

    fun selectActivePool(poolId: Long) {
        viewModelScope.launch {
            val current = repository.getSettings()
            repository.saveSettings(current.copy(activePoolId = poolId))
        }
    }

    fun savePool(
        existingId: Long,
        name: String,
        host: String,
        portStr: String,
        useTls: Boolean,
        worker: String,
        password: String?,
        payoutMethod: String,
        minPayoutSatsStr: String,
        rewardMethod: String,
        supportsLightning: Boolean,
        notes: String
    ): String? {
        val cleanName = name.trim()
        val cleanHost = host.trim()
        val port = portStr.trim().toIntOrNull()
        val minPayout = minPayoutSatsStr.trim().toLongOrNull() ?: 0L

        if (cleanName.isEmpty()) return "Pool name is required."
        if (cleanHost.isEmpty() || cleanHost.contains("://") || cleanHost.contains(" ")) {
            return "Enter a valid hostname (e.g., stratum.pool.example) without protocol prefix."
        }
        if (port == null || port !in 1..65535) return "Port must be between 1 and 65535."
        if (worker.trim().isEmpty()) return "Worker username is required."
        if (minPayout < 0L) return "Minimum payout cannot be negative."

        viewModelScope.launch {
            val savedId = repository.savePool(
                PoolConfigEntity(
                    id = existingId,
                    name = cleanName,
                    host = cleanHost,
                    port = port,
                    useTls = useTls,
                    workerUsername = worker.trim(),
                    payoutMethod = payoutMethod,
                    minPayoutSats = minPayout,
                    rewardMethod = rewardMethod.trim().ifEmpty { "FPPS / PPLNS" },
                    supportsLightning = supportsLightning,
                    notes = notes.trim()
                ),
                password = password
            )
            val current = repository.getSettings()
            if (current.activePoolId == null || existingId == 0L) {
                repository.saveSettings(current.copy(activePoolId = savedId))
            }
            _liveState.update { it.copy(userMessage = "Saved pool '$cleanName'.") }
        }
        return null
    }

    fun deletePool(pool: PoolConfigEntity) {
        viewModelScope.launch {
            if (_liveState.value.activePool?.id == pool.id && _liveState.value.isMiningRequested) {
                stopMining("Active pool removed")
            }
            repository.deletePool(pool)
        }
    }

    fun updateCpuLimit(percent: Int) {
        val clamped = percent.coerceIn(10, 100)
        miningEngine.configure(_liveState.value.settings.threadCount, clamped)
        viewModelScope.launch {
            val current = repository.getSettings()
            repository.saveSettings(current.copy(cpuLimitPercent = clamped))
        }
    }

    fun updateThreadCount(threads: Int) {
        val maxCores = _liveState.value.hardware.availableCores.coerceAtLeast(1)
        val clamped = threads.coerceIn(1, maxCores)
        miningEngine.configure(clamped, _liveState.value.settings.cpuLimitPercent)
        viewModelScope.launch {
            val current = repository.getSettings()
            repository.saveSettings(current.copy(threadCount = clamped))
        }
    }

    fun updateSafetySettings(
        thermalLimitC: Int,
        idleOnly: Boolean,
        chargingOnly: Boolean,
        autoResume: Boolean,
        backgroundService: Boolean
    ) {
        viewModelScope.launch {
            val current = repository.getSettings()
            repository.saveSettings(
                current.copy(
                    thermalLimitCelsius = thermalLimitC.coerceIn(36, 55),
                    idleOnlyMode = idleOnly,
                    chargingOnlyMode = chargingOnly,
                    autoResumeOnReconnect = autoResume,
                    backgroundServiceEnabled = backgroundService
                )
            )
        }
    }

    fun saveWalletConfig(
        onChain: String,
        lightning: String,
        workerId: String
    ): String? {
        val cleanOnChain = onChain.trim()
        val cleanLn = lightning.trim()
        if (cleanOnChain.isNotEmpty()) {
            val result = BitcoinAddressValidator.validateOnChain(cleanOnChain)
            if (!result.isValid) return result.message
        }
        if (cleanLn.isNotEmpty()) {
            val result = BitcoinAddressValidator.validateLightning(cleanLn)
            if (!result.isValid) return result.message
        }
        viewModelScope.launch {
            val current = repository.getSettings()
            repository.saveSettings(
                current.copy(
                    onChainAddress = cleanOnChain,
                    lightningDestination = cleanLn,
                    workerIdentifier = workerId.trim()
                )
            )
            _liveState.update {
                it.copy(userMessage = "Wallet configuration validated and saved locally.")
            }
        }
        return null
    }

    fun recordPoolEarning(poolName: String, amountSatsStr: String, status: String, note: String): String? {
        val amount = amountSatsStr.trim().toLongOrNull()
        if (amount == null || amount <= 0L) return "Enter a positive integer Satoshi amount."
        viewModelScope.launch {
            repository.recordEarning(
                EarningsRecordEntity(
                    poolName = poolName.trim().ifEmpty { _liveState.value.activePool?.name ?: "Manual Entry" },
                    amountSats = amount,
                    status = status,
                    sourceNote = note.trim().ifEmpty { "Pool-reported credit" }
                )
            )
            _liveState.update { it.copy(userMessage = "Logged $amount sat ($status).") }
        }
        return null
    }

    fun recordPayout(
        poolName: String,
        amountSatsStr: String,
        rail: String,
        destination: String,
        txid: String
    ): String? {
        val amount = amountSatsStr.trim().toLongOrNull()
        if (amount == null || amount <= 0L) return "Enter a positive integer Satoshi amount."
        val cleanDest = destination.trim()
        if (cleanDest.isEmpty()) return "Payment destination is required."

        val validation = if (rail == "LIGHTNING") {
            BitcoinAddressValidator.validateLightning(cleanDest)
        } else {
            BitcoinAddressValidator.validateOnChain(cleanDest)
        }
        if (!validation.isValid) return validation.message

        viewModelScope.launch {
            repository.recordPayout(
                PayoutRecordEntity(
                    poolName = poolName.trim().ifEmpty { _liveState.value.activePool?.name ?: "Pool Payout" },
                    amountSats = amount,
                    rail = rail,
                    destination = cleanDest,
                    txid = txid.trim().lowercase(),
                    status = "PENDING",
                    verifiedOnChain = false,
                    verificationNote = if (rail == "LIGHTNING") "Awaiting Lightning receipt check" else "Unverified — tap Verify TXID"
                )
            )
            _liveState.update { it.copy(userMessage = "Payout record saved ($rail).") }
        }
        return null
    }

    fun verifyPayoutTx(payout: PayoutRecordEntity) {
        if (payout.txid.isBlank()) {
            _liveState.update { it.copy(lastError = "No on-chain TXID recorded for this payout.") }
            return
        }
        viewModelScope.launch {
            _liveState.update { it.copy(verifyingPayoutId = payout.id) }
            val result = mempoolVerifier.verifyTransaction(payout.txid)
            repository.updatePayoutVerification(
                id = payout.id,
                status = if (result.confirmed) "CONFIRMED" else payout.status,
                verified = result.verified && result.confirmed,
                note = result.message
            )
            _liveState.update {
                it.copy(
                    verifyingPayoutId = null,
                    userMessage = result.message
                )
            }
        }
    }

    fun deleteEarning(record: EarningsRecordEntity) {
        viewModelScope.launch { repository.deleteEarning(record) }
    }

    fun deletePayout(payout: PayoutRecordEntity) {
        viewModelScope.launch { repository.deletePayout(payout) }
    }

    fun runSelfTest() {
        viewModelScope.launch(Dispatchers.Default) {
            val result = Sha256dHasher.runGenesisBlockSelfTest()
            stratumClient.appendLog(
                if (result.passed) "SYS" else "ERR",
                "SHA-256d Genesis Vector Self-Test: ${if (result.passed) "PASSED" else "FAILED"} (${String.format("%.2f", result.durationMs)} ms)"
            )
            _liveState.update { it.copy(selfTestResult = result) }
        }
    }

    fun clearLogs() = stratumClient.clearLogs()

    fun dismissBanner() {
        _liveState.update { it.copy(lastError = null, userMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        pendingConnectJob?.cancel()
        pendingConnectJob = null
        MiningForegroundService.onStopRequested = null
        miningEngine.stop()
        stratumClient.disconnect()
    }
}
