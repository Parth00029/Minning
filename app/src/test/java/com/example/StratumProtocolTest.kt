package com.example

import com.example.stratum.StratumProtocolParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StratumProtocolTest {

    @Test
    fun `parses valid mining subscribe response`() {
        val line = """{"id":1,"result":[[["mining.set_difficulty","b4b6693b72a50c7116db18d6497cac52"],["mining.notify","ae6812eb4cd7735a302a8a9dd95cf71f"]],"08000002",4],"error":null}"""
        val msg = StratumProtocolParser.parseLine(line, subscribeId = 1L)
        assertTrue(msg is StratumProtocolParser.IncomingMessage.SubscribeResponse)
        val sub = msg as StratumProtocolParser.IncomingMessage.SubscribeResponse
        assertEquals("08000002", sub.extranonce1)
        assertEquals(4, sub.extranonce2Size)
    }

    @Test
    fun `parses valid mining set difficulty notification`() {
        val line = """{"id":null,"method":"mining.set_difficulty","params":[512.5]}"""
        val msg = StratumProtocolParser.parseLine(line)
        assertTrue(msg is StratumProtocolParser.IncomingMessage.SetDifficulty)
        assertEquals(512.5, (msg as StratumProtocolParser.IncomingMessage.SetDifficulty).difficulty, 0.0001)
    }

    @Test
    fun `parses valid mining notify job`() {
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
    }

    @Test
    fun `parses share acceptance and rejection responses`() {
        val accept = StratumProtocolParser.parseLine("""{"id":4,"result":true,"error":null}""")
        assertTrue(accept is StratumProtocolParser.IncomingMessage.BooleanResponse)
        assertTrue((accept as StratumProtocolParser.IncomingMessage.BooleanResponse).result)

        val reject = StratumProtocolParser.parseLine("""{"id":5,"result":false,"error":[21,"Job not found",null]}""")
        assertTrue(reject is StratumProtocolParser.IncomingMessage.BooleanResponse)
        val r = reject as StratumProtocolParser.IncomingMessage.BooleanResponse
        assertEquals(false, r.result)
        assertEquals("Job not found", r.errorMessage)
    }

    @Test
    fun `rejects oversized and malformed json safely`() {
        val oversized = "x".repeat(StratumProtocolParser.MAX_LINE_LENGTH_BYTES + 10)
        assertTrue(StratumProtocolParser.parseLine(oversized) is StratumProtocolParser.IncomingMessage.Invalid)
        assertTrue(StratumProtocolParser.parseLine("{bad json") is StratumProtocolParser.IncomingMessage.Invalid)
    }
}
