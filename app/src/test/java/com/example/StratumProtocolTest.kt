package com.example

import com.example.mining.FoundShare
import com.example.mining.MiningStatus
import com.example.stratum.StratumClient
import com.example.stratum.StratumEndpoint
import com.example.stratum.StratumLineFramer
import com.example.stratum.StratumProtocolParser
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StratumProtocolTest {

    @Test
    fun `parses standard Braiins Pool nested subscribe response`() {
        val line = """{"id":1,"result":[[["mining.set_difficulty","b4b6693b72a50c7116db18d6497cac52"],["mining.notify","ae6812eb4cd7735a302a8a9dd95cf71f"]],"08000002",4],"error":null}"""
        val msg = StratumProtocolParser.parseLine(line, subscribeId = 1L)
        assertTrue(msg is StratumProtocolParser.IncomingMessage.SubscribeResponse)
        val sub = msg as StratumProtocolParser.IncomingMessage.SubscribeResponse
        assertEquals(1L, sub.id)
        assertEquals("08000002", sub.extranonce1)
        assertEquals(4, sub.extranonce2Size)
        assertFalse(sub.paddedOddLength)
        assertEquals(2, sub.subscriptions.size)
    }

    @Test
    fun `parses single subscription and flat tuple subscribe formats`() {
        val single = """{"id":1,"result":[[["mining.notify","sub-1"]],"a1b2c3d4e5f60708",8],"error":null}"""
        val s1 = StratumProtocolParser.parseLine(single, subscribeId = 1L) as StratumProtocolParser.IncomingMessage.SubscribeResponse
        assertEquals("a1b2c3d4e5f60708", s1.extranonce1)
        assertEquals(8, s1.extranonce2Size)

        val flat = """{"id":"1","result":[["mining.notify","sub-2"],"deadbeef",4],"error":[]}"""
        val s2 = StratumProtocolParser.parseLine(flat, subscribeId = 1L) as StratumProtocolParser.IncomingMessage.SubscribeResponse
        assertEquals("deadbeef", s2.extranonce1)
        assertEquals(4, s2.extranonce2Size)
    }

    @Test
    fun `normalizes odd-length and 0x-prefixed extranonce1 safely`() {
        val odd = """{"id":1,"result":[[["mining.notify","sub"]],"8000002",4],"error":null}"""
        val rOdd = StratumProtocolParser.parseLine(odd, subscribeId = 1L) as StratumProtocolParser.IncomingMessage.SubscribeResponse
        assertEquals("08000002", rOdd.extranonce1)
        assertTrue(rOdd.paddedOddLength)

        val prefixed = """{"id":1,"result":[[["mining.notify","sub"]],"0x0A1B2C3D",4],"error":null}"""
        val rPre = StratumProtocolParser.parseLine(prefixed, subscribeId = 1L) as StratumProtocolParser.IncomingMessage.SubscribeResponse
        assertEquals("0a1b2c3d", rPre.extranonce1)
        assertFalse(rPre.paddedOddLength)
    }

    @Test
    fun `rejects non-hex extranonce1, arrays in result1, and invalid result0 or result2`() {
        val badHex = """{"id":1,"result":[[["mining.notify","sub"]],"not-hex-value",4],"error":null}"""
        assertTrue(StratumProtocolParser.parseLine(badHex, subscribeId = 1L) is StratumProtocolParser.IncomingMessage.Invalid)

        val arrayAsEx1 = """{"id":1,"result":[[["mining.notify","sub"]],["08000002"],4],"error":null}"""
        assertTrue(StratumProtocolParser.parseLine(arrayAsEx1, subscribeId = 1L) is StratumProtocolParser.IncomingMessage.Invalid)

        val objectAsEx1 = """{"id":1,"result":[[["mining.notify","sub"]],{"ex1":"08000002"},4],"error":null}"""
        assertTrue(StratumProtocolParser.parseLine(objectAsEx1, subscribeId = 1L) is StratumProtocolParser.IncomingMessage.Invalid)

        val stringAsResult0 = """{"id":1,"result":["08000002","deadbeef",4],"error":null}"""
        assertTrue(StratumProtocolParser.parseLine(stringAsResult0, subscribeId = 1L) is StratumProtocolParser.IncomingMessage.Invalid)

        val fractionalEx2 = """{"id":1,"result":[[["mining.notify","sub"]],"08000002",4.5],"error":null}"""
        assertTrue(StratumProtocolParser.parseLine(fractionalEx2, subscribeId = 1L) is StratumProtocolParser.IncomingMessage.Invalid)
    }

    @Test
    fun `parses Braiins set_difficulty values 1024 2048 8192`() {
        for (diff in listOf(1024.0, 2048.0, 8192.0)) {
            val line = """{"id":null,"method":"mining.set_difficulty","params":[${diff.toInt()}]}"""
            val msg = StratumProtocolParser.parseLine(line)
            assertTrue(msg is StratumProtocolParser.IncomingMessage.SetDifficulty)
            assertEquals(diff, (msg as StratumProtocolParser.IncomingMessage.SetDifficulty).difficulty, 0.0001)
        }
    }

    @Test
    fun `parses valid mining notify job and share responses`() {
        val prevHash = "ab".repeat(32)
        val branch = "cd".repeat(32)
        val line = """{"id":null,"method":"mining.notify","params":["bf","$prevHash","010000","020000",["$branch"],"20000000","1a44b9f2","504e86ed",true]}"""
        val msg = StratumProtocolParser.parseLine(line)
        assertTrue(msg is StratumProtocolParser.IncomingMessage.Notify)
        val notify = msg as StratumProtocolParser.IncomingMessage.Notify
        assertEquals("bf", notify.jobId)
        assertEquals(prevHash, notify.prevHash)
        assertEquals(1, notify.merkleBranch.size)
        assertTrue(notify.cleanJobs)

        val accept = StratumProtocolParser.parseLine("""{"id":4,"result":true,"error":null}""")
        assertTrue(accept is StratumProtocolParser.IncomingMessage.BooleanResponse)
        assertTrue((accept as StratumProtocolParser.IncomingMessage.BooleanResponse).result)

        val reject = StratumProtocolParser.parseLine("""{"id":5,"result":false,"error":[21,"Job not found",null]}""")
        assertTrue(reject is StratumProtocolParser.IncomingMessage.BooleanResponse)
        val r = reject as StratumProtocolParser.IncomingMessage.BooleanResponse
        assertFalse(r.result)
        assertEquals("[21] Job not found", r.errorMessage)
    }

    @Test
    fun `rejects oversized and malformed json safely`() {
        val oversized = "x".repeat(StratumProtocolParser.MAX_LINE_LENGTH_BYTES + 10)
        assertTrue(StratumProtocolParser.parseLine(oversized) is StratumProtocolParser.IncomingMessage.Invalid)
        assertTrue(StratumProtocolParser.parseLine("{bad json") is StratumProtocolParser.IncomingMessage.Invalid)
    }

    @Test
    fun `line framer handles partial reads, multiple lines per packet, CRLF, and BOM`() {
        val payload = "\uFEFF{\"id\":1,\"a\":1}\r\n{\"id\":2,\"b\":2}\n{\"id\":3,\"c\":3}"
        val bytes = payload.toByteArray(StandardCharsets.UTF_8)

        // Simulate slow partial network reads (3 bytes per read call)
        val trickleStream = object : InputStream() {
            private var pos = 0
            override fun read(): Int = if (pos < bytes.size) bytes[pos++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= bytes.size) return -1
                val take = minOf(len, 3, bytes.size - pos)
                System.arraycopy(bytes, pos, b, off, take)
                pos += take
                return take
            }
        }
        val framer = StratumLineFramer(trickleStream, chunkSize = 5)
        assertEquals("""{"id":1,"a":1}""", framer.readLine())
        assertEquals("""{"id":2,"b":2}""", framer.readLine())
        assertEquals("""{"id":3,"c":3}""", framer.readLine())
        assertNull(framer.readLine())

        // Also verify single-packet multi-message read
        val burstFramer = StratumLineFramer(ByteArrayInputStream(bytes))
        assertEquals("""{"id":1,"a":1}""", burstFramer.readLine())
        assertEquals("""{"id":2,"b":2}""", burstFramer.readLine())
        assertEquals("""{"id":3,"c":3}""", burstFramer.readLine())
        assertNull(burstFramer.readLine())
    }

    @Test
    fun `end to end stratum client completes handshake, receives job, submits share, and hides password`() = runBlocking {
        val serverSocket = ServerSocket(0)
        val port = serverSocket.localPort
        val secretPassword = "super-secret-pool-password"
        val receivedLines = mutableListOf<String>()

        val serverThread = Thread {
            serverSocket.accept().use { client ->
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8))

                // 1. Expect mining.subscribe (id=1)
                val subLine = reader.readLine() ?: return@use
                synchronized(receivedLines) { receivedLines.add(subLine) }
                // Send subscribe response + difficulty + notify packed together in one TCP write
                val prevHash = "11".repeat(32)
                val branch = "22".repeat(32)
                writer.write("""{"id":1,"result":[[["mining.set_difficulty","s1"],["mining.notify","s2"]],"08000002",4],"error":null}""" + "\n")
                writer.write("""{"id":null,"method":"mining.set_difficulty","params":[2048]}""" + "\n")
                writer.write("""{"id":null,"method":"mining.notify","params":["job42","$prevHash","010000","020000",["$branch"],"20000000","1a44b9f2","65000001",true]}""" + "\n")
                writer.flush()

                // 2. Expect mining.authorize (id=2)
                val authLine = reader.readLine() ?: return@use
                synchronized(receivedLines) { receivedLines.add(authLine) }
                writer.write("""{"id":2,"result":true,"error":null}""" + "\n")
                writer.flush()

                // 3. Expect mining.submit (id=3)
                val submitLine = reader.readLine() ?: return@use
                synchronized(receivedLines) { receivedLines.add(submitLine) }
                writer.write("""{"id":3,"result":true,"error":null}""" + "\n")
                writer.flush()
                Thread.sleep(200)
            }
        }
        serverThread.isDaemon = true
        serverThread.start()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = StratumClient(scope, connectTimeoutMs = 5_000, readTimeoutMs = 5_000)
        try {
            client.connect(
                StratumEndpoint(
                    host = "127.0.0.1",
                    port = port,
                    useTls = false,
                    worker = "testworker.r1",
                    password = secretPassword
                )
            )

            // Wait for job publication after subscribe + authorize
            var waited = 0
            while (client.currentJob.value == null && waited < 50) {
                delay(50)
                waited++
            }
            val job = client.currentJob.value
            assertNotNull("Expected valid mining job after handshake", job)
            assertEquals("job42", job!!.jobId)
            assertEquals("08000002", job.extranonce1)
            assertEquals(4, job.extranonce2Size)
            assertEquals(2048.0, job.difficulty, 0.001)

            // Submit a share tagged with current sessionEpoch
            client.submitShare(
                FoundShare(
                    jobId = job.jobId,
                    extranonce2 = "00000001",
                    nTime = job.nTime,
                    nonceHex = "7c2bac1d",
                    displayHashHex = "00".repeat(32),
                    difficulty = job.difficulty,
                    actualShareDiff = 4096.0,
                    sessionEpoch = job.sessionEpoch
                )
            )

            // Wait for SHARE_ACCEPTED diagnostic log
            waited = 0
            while (client.logs.value.none { it.message.contains("SHARE_ACCEPTED") } && waited < 50) {
                delay(50)
                waited++
            }

            val allLogs = client.logs.value.joinToString("\n") { it.message }
            assertTrue(allLogs.contains("SUBSCRIBE_SENT"))
            assertTrue(allLogs.contains("SUBSCRIBE_RESPONSE_RECEIVED"))
            assertTrue(allLogs.contains("SUBSCRIBE_SUCCESS"))
            assertTrue(allLogs.contains("EXTRANONCE_VALIDATED"))
            assertTrue(allLogs.contains("AUTHORIZE_SENT"))
            assertTrue(allLogs.contains("AUTHORIZE_SUCCESS"))
            assertTrue(allLogs.contains("MINING_JOB_RECEIVED"))
            assertTrue(allLogs.contains("SHARE_SUBMITTED"))
            assertTrue(allLogs.contains("SHARE_ACCEPTED"))
            assertFalse("Password must NEVER appear in logs", allLogs.contains(secretPassword))
        } finally {
            client.disconnect()
            scope.cancel()
            serverSocket.close()
        }
    }

    @Test
    fun `parses mining_set_extranonce, client_show_message, mining_ping, and redacts secrets`() {
        val setEx = StratumProtocolParser.parseLine(
            """{"id":null,"method":"mining.set_extranonce","params":["0a1b2c3d",8]}"""
        ) as StratumProtocolParser.IncomingMessage.SetExtranonce
        assertEquals("0a1b2c3d", setEx.extranonce1)
        assertEquals(8, setEx.extranonce2Size)

        val ping = StratumProtocolParser.parseLine(
            """{"id":9,"method":"mining.ping","params":[]}"""
        ) as StratumProtocolParser.IncomingMessage.ServerRequest
        assertEquals(9L, ping.id)
        assertEquals("mining.ping", ping.method)

        val msg = StratumProtocolParser.parseLine(
            """{"id":null,"method":"client.show_message","params":["Welcome miner"]}"""
        ) as StratumProtocolParser.IncomingMessage.ShowMessage
        assertEquals("Welcome miner", msg.message)

        val redacted = StratumProtocolParser.sanitizeForLog(
            """{"error":"bad secretPass123"}""",
            sensitiveValues = listOf("secretPass123")
        )
        assertFalse(redacted.contains("secretPass123"))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun `invalid subscribe response logs raw response, fails fast, and never sends authorize`() = runBlocking {
        val serverSocket = ServerSocket(0)
        val port = serverSocket.localPort
        var sawAuthorize = false

        val serverThread = Thread {
            serverSocket.accept().use { client ->
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8))
                val subLine = reader.readLine() ?: return@use
                if (subLine.contains("mining.subscribe")) {
                    writer.write("""{"id":1,"result":[[["mining.notify","s1"]],"not-hex!",4],"error":null}""" + "\n")
                    writer.flush()
                }
                val nextLine = try {
                    reader.readLine()
                } catch (_: Exception) {
                    null
                }
                if (nextLine != null && nextLine.contains("mining.authorize")) {
                    sawAuthorize = true
                }
            }
        }
        serverThread.isDaemon = true
        serverThread.start()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = StratumClient(scope, connectTimeoutMs = 5_000, readTimeoutMs = 5_000)
        try {
            client.connect(
                StratumEndpoint(
                    host = "127.0.0.1",
                    port = port,
                    useTls = false,
                    worker = "testworker.r1",
                    password = "x"
                )
            )
            var waited = 0
            while (client.logs.value.none { it.message.contains("SUBSCRIBE_PARSE_FAILED") } && waited < 50) {
                delay(50)
                waited++
            }
            val allLogs = client.logs.value.joinToString("\n") { it.message }
            assertTrue(allLogs.contains(StratumClient.CLIENT_BUILD_MARKER))
            assertTrue(allLogs.contains("SUBSCRIBE_SENT"))
            assertTrue(allLogs.contains("SUBSCRIBE_RESPONSE_RECEIVED"))
            assertTrue(allLogs.contains("SUBSCRIBE_PARSE_FAILED"))
            assertTrue(allLogs.contains("not-hex!"))
            assertFalse(allLogs.contains("AUTHORIZE_SENT"))
            assertFalse("Deterministic subscribe parse failure must not spin into reconnect loop", allLogs.contains("RECONNECTING"))
            assertFalse("Must not send mining.authorize after invalid subscribe", sawAuthorize)
            assertEquals(MiningStatus.DISCONNECTED, client.status.value)
            assertNull(client.currentJob.value)
        } finally {
            client.disconnect()
            scope.cancel()
            serverSocket.close()
        }
    }

    @Test
    fun `rapid consecutive connect calls supersede prior session cleanly`() = runBlocking {
        val server1 = ServerSocket(0)
        val server2 = ServerSocket(0)
        val server1Accepted = AtomicInteger(0)
        val server2Accepted = AtomicInteger(0)
        val prevHash = "33".repeat(32)
        val branch = "44".repeat(32)
        val releaseServer2 = CountDownLatch(1)

        val t1 = Thread {
            try {
                server1.accept().use {
                    server1Accepted.incrementAndGet()
                    // Hold connection open briefly to simulate a slow handshake/response
                    Thread.sleep(400)
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }

        val t2 = Thread {
            try {
                server2.accept().use { s2 ->
                    server2Accepted.incrementAndGet()
                    val reader = BufferedReader(InputStreamReader(s2.getInputStream(), StandardCharsets.UTF_8))
                    val writer = BufferedWriter(OutputStreamWriter(s2.getOutputStream(), StandardCharsets.UTF_8))
                    reader.readLine() ?: return@use
                    writer.write("""{"id":1,"result":[[["mining.notify","s2"]],"aabbccdd",8],"error":null}""" + "\n")
                    writer.write("""{"id":null,"method":"mining.set_difficulty","params":[1024]}""" + "\n")
                    writer.write("""{"id":null,"method":"mining.notify","params":["job-new","$prevHash","010000","020000",["$branch"],"20000000","1a44b9f2","65000002",true]}""" + "\n")
                    writer.flush()
                    reader.readLine() ?: return@use
                    writer.write("""{"id":2,"result":true,"error":null}""" + "\n")
                    writer.flush()
                    releaseServer2.await()
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val client = StratumClient(scope, connectTimeoutMs = 5_000, readTimeoutMs = 5_000)
        try {
            client.connect(StratumEndpoint("127.0.0.1", server1.localPort, false, "w1", "x"))
            delay(20)
            client.connect(StratumEndpoint("127.0.0.1", server2.localPort, false, "w2", "x"))

            var waited = 0
            while (client.currentJob.value == null && waited < 60) {
                delay(50)
                waited++
            }
            val activeJob = client.currentJob.value
            assertNotNull("Second connection must complete and publish job", activeJob)
            assertEquals("job-new", activeJob!!.jobId)
            assertEquals("aabbccdd", activeJob.extranonce1)
            assertEquals(8, activeJob.extranonce2Size)
            assertEquals(MiningStatus.CONNECTED, client.status.value)
            assertEquals(1, server2Accepted.get())
            // Give superseded thread time to finish cleanup and verify it did NOT wipe active session
            delay(550)
            assertEquals(MiningStatus.CONNECTED, client.status.value)
            assertEquals("job-new", client.currentJob.value?.jobId)
        } finally {
            releaseServer2.countDown()
            client.disconnect()
            scope.cancel()
            server1.close()
            server2.close()
            t1.join(500)
            t2.join(500)
        }
    }
}
