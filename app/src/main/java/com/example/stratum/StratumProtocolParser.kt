package com.example.stratum

import com.example.mining.HexUtils
import com.example.mining.MiningJob
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

/**
 * Pure-Kotlin Stratum V1 JSON-RPC message builder and strict validator/parser.
 * Protects against malformed or oversized pool payloads before values reach the mining engine.
 */
object StratumProtocolParser {
    const val MAX_LINE_LENGTH_BYTES = 64 * 1024 // 64 KB cap against malicious responses

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    sealed class IncomingMessage {
        data class SubscribeResponse(
            val id: Long,
            val extranonce1: String,
            val extranonce2Size: Int
        ) : IncomingMessage()

        data class BooleanResponse(
            val id: Long,
            val result: Boolean,
            val errorMessage: String?
        ) : IncomingMessage()

        data class SetDifficulty(val difficulty: Double) : IncomingMessage()

        data class Notify(
            val jobId: String,
            val prevHash: String,
            val coinb1: String,
            val coinb2: String,
            val merkleBranch: List<String>,
            val version: String,
            val nBits: String,
            val nTime: String,
            val cleanJobs: Boolean
        ) : IncomingMessage()

        data class Unknown(val method: String?, val id: Long?, val raw: String) : IncomingMessage()
        data class Invalid(val reason: String) : IncomingMessage()
    }

    fun buildSubscribe(id: Long, userAgent: String = "SatoshiMiner-Android/1.0"): String {
        return """{"id":$id,"method":"mining.subscribe","params":["${escapeJson(userAgent)}"]}"""
    }

    fun buildAuthorize(id: Long, worker: String, password: String): String {
        return """{"id":$id,"method":"mining.authorize","params":["${escapeJson(worker)}","${escapeJson(password)}"]}"""
    }

    fun buildSubmit(
        id: Long,
        worker: String,
        jobId: String,
        extranonce2: String,
        nTime: String,
        nonceHex: String
    ): String {
        return """{"id":$id,"method":"mining.submit","params":["${escapeJson(worker)}","${escapeJson(jobId)}","${escapeJson(extranonce2)}","${escapeJson(nTime)}","${escapeJson(nonceHex)}"]}"""
    }

    fun parseLine(rawLine: String, subscribeId: Long? = null): IncomingMessage {
        if (rawLine.length > MAX_LINE_LENGTH_BYTES) {
            return IncomingMessage.Invalid("Stratum message exceeded 64 KB safety limit")
        }
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) return IncomingMessage.Invalid("Empty message")

        val json = try {
            mapAdapter.fromJson(trimmed)
        } catch (e: Exception) {
            return IncomingMessage.Invalid("Malformed JSON: ${e.message}")
        } ?: return IncomingMessage.Invalid("JSON decoded to null")

        val method = json["method"] as? String
        val id = (json["id"] as? Number)?.toLong()
        val params = json["params"] as? List<*>

        if (method != null) {
            return when (method) {
                "mining.set_difficulty" -> parseSetDifficulty(params)
                "mining.notify" -> parseNotify(params)
                else -> IncomingMessage.Unknown(method, id, trimmed)
            }
        }

        if (id != null) {
            val error = parseError(json["error"])
            val result = json["result"]

            if (subscribeId != null && id == subscribeId) {
                if (error != null) {
                    return IncomingMessage.BooleanResponse(id, false, error)
                }
                return parseSubscribeResult(id, result)
            }

            return when (result) {
                is Boolean -> IncomingMessage.BooleanResponse(id, result, error)
                null -> IncomingMessage.BooleanResponse(id, false, error ?: "Null pool response")
                else -> IncomingMessage.Unknown(null, id, trimmed)
            }
        }

        return IncomingMessage.Unknown(null, null, trimmed)
    }

    private fun parseSubscribeResult(id: Long, result: Any?): IncomingMessage {
        val list = result as? List<*>
            ?: return IncomingMessage.Invalid("Invalid mining.subscribe result format")
        if (list.size < 3) {
            return IncomingMessage.Invalid("mining.subscribe missing extranonce fields")
        }
        val extranonce1 = (list[1] as? String)?.trim()
            ?: return IncomingMessage.Invalid("Invalid extranonce1 value")
        if (!HexUtils.isValidHex(extranonce1)) {
            return IncomingMessage.Invalid("extranonce1 is not valid hex")
        }
        val extranonce2Size = (list[2] as? Number)?.toInt()
            ?: return IncomingMessage.Invalid("Invalid extranonce2_size value")
        if (extranonce2Size !in 1..8) {
            return IncomingMessage.Invalid("Unsupported extranonce2_size: $extranonce2Size")
        }
        return IncomingMessage.SubscribeResponse(id, extranonce1.lowercase(), extranonce2Size)
    }

    private fun parseSetDifficulty(params: List<*>?): IncomingMessage {
        val diff = (params?.firstOrNull() as? Number)?.toDouble()
            ?: return IncomingMessage.Invalid("Invalid mining.set_difficulty param")
        if (!diff.isFinite() || diff <= 0.0) {
            return IncomingMessage.Invalid("Difficulty must be positive and finite")
        }
        return IncomingMessage.SetDifficulty(diff)
    }

    private fun parseNotify(params: List<*>?): IncomingMessage {
        if (params == null || params.size < 9) {
            return IncomingMessage.Invalid("mining.notify requires 9 parameters")
        }
        val jobId = (params[0] as? String)?.takeIf { it.isNotBlank() && it.length <= 128 }
            ?: return IncomingMessage.Invalid("Invalid job_id")
        val prevHash = (params[1] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid prevhash")
        val coinb1 = (params[2] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid coinb1")
        val coinb2 = (params[3] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid coinb2")
        val rawBranch = params[4] as? List<*>
            ?: return IncomingMessage.Invalid("Invalid merkle_branch")
        val version = (params[5] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid version")
        val nBits = (params[6] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid nbits")
        val nTime = (params[7] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid ntime")
        val cleanJobs = params[8] as? Boolean ?: false

        if (!HexUtils.isValidHex(prevHash, 32)) {
            return IncomingMessage.Invalid("prevhash must be 32-byte hex")
        }
        if (!HexUtils.isValidHex(coinb1) || !HexUtils.isValidHex(coinb2)) {
            return IncomingMessage.Invalid("coinbase parts must be valid hex")
        }
        val branches = rawBranch.mapNotNull { (it as? String)?.trim()?.lowercase() }
        if (branches.size != rawBranch.size || branches.any { !HexUtils.isValidHex(it, 32) }) {
            return IncomingMessage.Invalid("Invalid merkle_branch hex element")
        }
        if (!HexUtils.isValidHex(version, 4) || !HexUtils.isValidHex(nBits, 4) || !HexUtils.isValidHex(nTime, 4)) {
            return IncomingMessage.Invalid("version, nbits, and ntime must be 4-byte hex")
        }

        return IncomingMessage.Notify(
            jobId = jobId,
            prevHash = prevHash,
            coinb1 = coinb1,
            coinb2 = coinb2,
            merkleBranch = branches,
            version = version,
            nBits = nBits,
            nTime = nTime,
            cleanJobs = cleanJobs
        )
    }

    private fun parseError(errorField: Any?): String? {
        return when (errorField) {
            null -> null
            is String -> errorField
            is List<*> -> errorField.getOrNull(1)?.toString() ?: errorField.toString()
            else -> errorField.toString()
        }
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (c in value) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code < 0x20) {
                    sb.append(String.format("\\u%04x", c.code))
                } else {
                    sb.append(c)
                }
            }
        }
        return sb.toString()
    }

    fun toMiningJob(
        notify: IncomingMessage.Notify,
        difficulty: Double,
        extranonce1: String,
        extranonce2Size: Int
    ): MiningJob {
        return MiningJob(
            jobId = notify.jobId,
            prevHash = notify.prevHash,
            coinb1 = notify.coinb1,
            coinb2 = notify.coinb2,
            merkleBranch = notify.merkleBranch,
            version = notify.version,
            nBits = notify.nBits,
            nTime = notify.nTime,
            cleanJobs = notify.cleanJobs,
            difficulty = difficulty,
            extranonce1 = extranonce1,
            extranonce2Size = extranonce2Size
        )
    }
}
