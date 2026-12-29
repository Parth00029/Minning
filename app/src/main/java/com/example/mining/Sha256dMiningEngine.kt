package com.example.mining

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToLong

/**
 * Multi-threaded real SHA-256d CPU mining engine.
 * Keeps all heavy hashing off the UI thread and measures true hash throughput from monotonic
 * timestamps and actual loop iterations.
 */
class Sha256dMiningEngine(
    private val onShareFound: (FoundShare) -> Unit,
    private val onEngineError: (String) -> Unit,
    private val onHashingStarted: ((MiningJob) -> Unit)? = null
) {
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val jobGeneration = AtomicLong(0L)
    private val currentJob = AtomicReference<MiningJob?>(null)
    private val extranonce2Counter = AtomicLong(0L)
    private val totalHashes = AtomicLong(0L)
    private val windowHashes = AtomicLong(0L)
    private val lastSampleTimeNs = AtomicLong(0L)
    private val startedAtNs = AtomicLong(0L)
    private val lastAnnouncedJobGen = AtomicLong(-1L)

    @Volatile
    private var threadCount: Int = 1

    @Volatile
    private var cpuLimitPercent: Int = 50

    private val workers = CopyOnWriteArrayList<Thread>()

    val isRunning: Boolean get() = running.get()
    val isPaused: Boolean get() = paused.get()
    val hasActiveJob: Boolean get() = currentJob.get() != null

    fun configure(threads: Int, cpuPercent: Int) {
        val maxCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val newThreads = threads.coerceIn(1, maxCores)
        val newCpu = cpuPercent.coerceIn(10, 100)
        val threadsChanged = newThreads != threadCount
        threadCount = newThreads
        cpuLimitPercent = newCpu
        if (running.get() && threadsChanged) {
            restartWorkers()
        }
    }

    fun updateJob(job: MiningJob) {
        val validationError = BitcoinBlockHeader.validateJob(job)
        if (validationError != null) {
            onEngineError("Rejected invalid mining job ${job.jobId}: $validationError")
            return
        }
        currentJob.set(job)
        if (job.cleanJobs) {
            extranonce2Counter.set(0L)
        }
        jobGeneration.incrementAndGet()
    }

    fun clearJob() {
        currentJob.set(null)
        extranonce2Counter.set(0L)
        jobGeneration.incrementAndGet()
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        paused.set(false)
        totalHashes.set(0L)
        windowHashes.set(0L)
        val now = System.nanoTime()
        startedAtNs.set(now)
        lastSampleTimeNs.set(now)
        spawnWorkers()
    }

    fun setPaused(pause: Boolean) {
        paused.set(pause)
        if (!pause) {
            lastSampleTimeNs.set(System.nanoTime())
            windowHashes.set(0L)
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        paused.set(false)
        stopWorkers()
    }

    fun getTotalHashes(): Long = totalHashes.get()

    /**
     * Reads and resets the instantaneous hashrate (H/s) over the elapsed monotonic window.
     */
    fun sampleCurrentHashrateHs(): Double {
        if (!running.get() || paused.get()) return 0.0
        val now = System.nanoTime()
        val prev = lastSampleTimeNs.getAndSet(now)
        val elapsedSec = (now - prev) / 1_000_000_000.0
        if (elapsedSec <= 0.05) return 0.0
        val count = windowHashes.getAndSet(0L)
        return count / elapsedSec
    }

    fun getAverageHashrateHs(): Double {
        if (!running.get()) return 0.0
        val elapsedSec = (System.nanoTime() - startedAtNs.get()) / 1_000_000_000.0
        if (elapsedSec <= 0.1) return 0.0
        return totalHashes.get() / elapsedSec
    }

    private fun restartWorkers() {
        stopWorkers()
        if (running.get()) {
            spawnWorkers()
        }
    }

    private fun stopWorkers() {
        val snapshot = workers.toList()
        workers.clear()
        for (t in snapshot) {
            t.interrupt()
        }
        for (t in snapshot) {
            try {
                t.join(250)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun spawnWorkers() {
        val count = threadCount
        for (workerIdx in 0 until count) {
            val thread = Thread({
                runWorkerLoop(workerIdx, count)
            }, "SatoshiMiner-SHA256d-$workerIdx").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY + 1
            }
            workers.add(thread)
            thread.start()
        }
    }

    private fun runWorkerLoop(workerIdx: Int, totalWorkers: Int) {
        val hasher = Sha256dHasher.HeaderHasher()
        val digestLE = ByteArray(32)
        val batchSize = 2048

        try {
            while (running.get() && !Thread.currentThread().isInterrupted) {
                if (paused.get()) {
                    Thread.sleep(200)
                    continue
                }

                val job = currentJob.get()
                if (job == null) {
                    Thread.sleep(150)
                    continue
                }

                val activeGen = jobGeneration.get()
                val validationError = BitcoinBlockHeader.validateJob(job)
                if (validationError != null) {
                    onEngineError("Skipped invalid job ${job.jobId}: $validationError")
                    Thread.sleep(150)
                    continue
                }
                val ex2Size = job.extranonce2Size.coerceIn(1, 16)
                val extranonce2Val = extranonce2Counter.getAndIncrement()
                val extranonce2Hex = HexUtils.encodeExtranonce2(extranonce2Val, ex2Size)

                val merkleRootLE = BitcoinBlockHeader.computeMerkleRootLE(
                    coinb1Hex = job.coinb1,
                    extranonce1Hex = job.extranonce1,
                    extranonce2Hex = extranonce2Hex,
                    coinb2Hex = job.coinb2,
                    merkleBranchHex = job.merkleBranch
                )
                val header80 = BitcoinBlockHeader.buildHeader80(
                    versionHex = job.version,
                    prevHashHex = job.prevHash,
                    merkleRootLE = merkleRootLE,
                    nTimeHex = job.nTime,
                    nBitsHex = job.nBits,
                    nonce = 0
                )
                hasher.prepareHeader(header80)

                val targetBE = DifficultyTarget.difficultyToTargetBytesBE(job.difficulty)

                // Emit HASHING_STARTED once per job generation across all worker threads
                val prevAnnounced = lastAnnouncedJobGen.get()
                if (prevAnnounced != activeGen && lastAnnouncedJobGen.compareAndSet(prevAnnounced, activeGen)) {
                    onHashingStarted?.invoke(job)
                }

                // Partition the 32-bit nonce space across worker threads to prevent duplicate work.
                val startNonce = (workerIdx.toLong() * 0x1_0000_0000L / totalWorkers).toInt()
                var nonce = startNonce
                var hashedInNonceSpace = 0L
                val maxNoncesPerExtranonce = 0x1_0000_0000L / totalWorkers

                while (
                    running.get() &&
                    !paused.get() &&
                    !Thread.currentThread().isInterrupted &&
                    jobGeneration.get() == activeGen &&
                    hashedInNonceSpace < maxNoncesPerExtranonce
                ) {
                    val batchStartNs = System.nanoTime()
                    var i = 0
                    while (i < batchSize && !Thread.currentThread().isInterrupted) {
                        hasher.hashWithNonce(nonce, digestLE)
                        if (DifficultyTarget.meetsTargetLE(digestLE, targetBE)) {
                            // Double-check job was not invalidated mid-batch before submitting
                            if (jobGeneration.get() == activeGen && currentJob.get()?.sessionEpoch == job.sessionEpoch) {
                                val displayHash = HexUtils.bytesToHex(HexUtils.reverseBytes(digestLE))
                                val actualDiff = DifficultyTarget.hashDifficulty(digestLE)
                                onShareFound(
                                    FoundShare(
                                        jobId = job.jobId,
                                        extranonce2 = extranonce2Hex,
                                        nTime = job.nTime,
                                        nonceHex = HexUtils.uint32ToHexBE(nonce),
                                        displayHashHex = displayHash,
                                        difficulty = job.difficulty,
                                        actualShareDiff = actualDiff,
                                        sessionEpoch = job.sessionEpoch
                                    )
                                )
                            }
                        }
                        nonce++
                        i++
                    }

                    hashedInNonceSpace += i
                    totalHashes.addAndGet(i.toLong())
                    windowHashes.addAndGet(i.toLong())

                    // Enforce user-configured CPU duty cycle (10% - 100%)
                    val limit = cpuLimitPercent
                    if (limit < 100) {
                        val workNs = (System.nanoTime() - batchStartNs).coerceAtLeast(100_000L)
                        val sleepNs = (workNs * (100 - limit) / limit.toDouble()).roundToLong()
                        val sleepMs = (sleepNs / 1_000_000L).coerceIn(1L, 250L)
                        Thread.sleep(sleepMs)
                    }
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Exception) {
            onEngineError("Mining worker error: ${e.message ?: e.javaClass.simpleName}")
        }
    }
}
