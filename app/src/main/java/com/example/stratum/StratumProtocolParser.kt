package com.example.stratum

import com.example.mining.HexUtils
import com.example.mining.MiningJob
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlin.math.floor

/**
 * Pure-Kotlin Stratum V1 JSON-RPC message builder and strict validator/parser.
 * Protects against malformed or oversized pool payloads before values reach the mining engine.
 */
object StratumProtocolParser {
    const val MAX_LINE_LENGTH_BYTES = 64 * 1024 // 64 KB cap against malicious responses
    const val USER_AGENT = "SatoshiMiner-Android/1.0"

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    sealed class IncomingMessage {
        data class SubscribeResponse(
            val id: Long,
            val subscriptions: List<String>,
            val extranonce1: String,
            val extranonce2Size: Int,
            val paddedOddLength: Boolean,
            val raw: String
        ) : IncomingMessage()

        data class BooleanResponse(
            val id: Long,
            val result: Boolean,
            val errorMessage: String?,
            val raw: String
        ) : IncomingMessage()

        data class SetDifficulty(
            val difficulty: Double,
            val raw: String
        ) : IncomingMessage()

        data class SetExtranonce(
            val extranonce1: String,
            val extranonce2Size: Int,
            val paddedOddLength: Boolean,
            val raw: String
        ) : IncomingMessage()

        data class Notify(
            val jobId: String,
            val prevHash: String,
            val coinb1: String,
            val coinb2: String,
            val merkleBranch: List<String>,
            val version: String,
            val nBits: String,
            val nTime: String,
            val cleanJobs: Boolean,
            val raw: String
        ) : IncomingMessage()

        data class ServerRequest(
            val id: Long,
            val method: String,
            val raw: String
        ) : IncomingMessage()

        data class ShowMessage(
            val message: String,
            val raw: String
        ) : IncomingMessage()

        data class Unknown(val method: String?, val id: Long?, val raw: String) : IncomingMessage()
        data class Invalid(
            val reason: String,
            val raw: String = "",
            val matchedId: Long? = null
        ) : IncomingMessage()
    }

    fun buildSubscribe(id: Long, userAgent: String = USER_AGENT): String {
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

    fun buildResultResponse(id: Long, resultJsonLiteral: String): String {
        return """{"id":$id,"result":$resultJsonLiteral,"error":null}"""
    }

    /**
     * Quick check to extract a JSON-RPC `id` from a raw line without throwing, used so the client
     * can always log `SUBSCRIBE_RESPONSE_RECEIVED` before validating `result`.
     */
    fun peekRpcId(rawLine: String): Long? {
        val trimmed = rawLine.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty() || trimmed.length > MAX_LINE_LENGTH_BYTES) return null
        val json = try {
            mapAdapter.fromJson(trimmed)
        } catch (_: Exception) {
            return null
        } ?: return null
        val method = (json["method"] as? String)?.takeIf { it.isNotBlank() }
        if (method != null) return null
        return parseRpcId(json["id"])
    }

    fun parseLine(
        rawLine: String,
        subscribeId: Long? = null,
        sensitiveValues: List<String> = emptyList()
    ): IncomingMessage {
        if (rawLine.length > MAX_LINE_LENGTH_BYTES) {
            return IncomingMessage.Invalid(
                reason = "Stratum message exceeded 64 KB safety limit",
                raw = sanitizeForLog(rawLine, 120, sensitiveValues)
            )
        }
        val trimmed = rawLine.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) {
            return IncomingMessage.Invalid("Empty message", "")
        }

        val json = try {
            mapAdapter.fromJson(trimmed)
        } catch (e: Exception) {
            return IncomingMessage.Invalid(
                reason = "Malformed JSON: ${e.message}",
                raw = sanitizeForLog(trimmed, sensitiveValues = sensitiveValues)
            )
        } ?: return IncomingMessage.Invalid(
            reason = "JSON decoded to null",
            raw = sanitizeForLog(trimmed, sensitiveValues = sensitiveValues)
        )

        val method = (json["method"] as? String)?.takeIf { it.isNotBlank() }
        val id = parseRpcId(json["id"])
        val params = json["params"] as? List<*>
        val safeRaw = sanitizeForLog(trimmed, sensitiveValues = sensitiveValues)

        // Distinguish server notifications/requests (method present) from RPC responses (id present, no method).
        if (method != null) {
            return when (method) {
                "mining.set_difficulty" -> parseSetDifficulty(params, safeRaw)
                "mining.set_extranonce" -> parseSetExtranonce(params, safeRaw)
                "mining.notify" -> parseNotify(params, safeRaw)
                "client.show_message" -> {
                    val msg = params?.firstOrNull()?.toString()?.trim().orEmpty()
                    IncomingMessage.ShowMessage(sanitizeForLog(msg, 200, sensitiveValues), safeRaw)
                }
                "mining.ping", "client.get_version" -> {
                    if (id != null) {
                        IncomingMessage.ServerRequest(id, method, safeRaw)
                    } else {
                        IncomingMessage.Unknown(method, null, safeRaw)
                    }
                }
                else -> IncomingMessage.Unknown(method, id, safeRaw)
            }
        }

        if (id != null) {
            val hasErrorKey = json.containsKey("error")
            val hasResultKey = json.containsKey("result")
            if (!hasErrorKey && !hasResultKey) {
                return IncomingMessage.Unknown(null, id, safeRaw)
            }

            val error = parseError(json["error"])
            val result = json["result"]

            if (subscribeId != null && id == subscribeId) {
                if (error != null) {
                    return IncomingMessage.BooleanResponse(id, false, error, safeRaw)
                }
                return parseSubscribeResult(id, result, safeRaw)
            }

            return when (result) {
                is Boolean -> IncomingMessage.BooleanResponse(id, result, error, safeRaw)
                null -> IncomingMessage.BooleanResponse(id, false, error ?: "Null pool response", safeRaw)
                else -> IncomingMessage.Unknown(null, id, safeRaw)
            }
        }

        return IncomingMessage.Unknown(null, null, safeRaw)
    }

    /**
     * Strictly parses a Stratum V1 `mining.subscribe` result array:
     *   result[0] = subscription info array (or null) — never treated as extranonce1
     *   result[1] = extranonce1 hex string
     *   result[2] = extranonce2_size integer (1..16 bytes)
     */
    private fun parseSubscribeResult(id: Long, result: Any?, safeRaw: String): IncomingMessage {
        val list = result as? List<*>
            ?: return IncomingMessage.Invalid(
                reason = "Invalid mining.subscribe result format (expected array, got ${result?.javaClass?.simpleName ?: "null"})",
                raw = safeRaw,
                matchedId = id
            )
        if (list.size < 3) {
            return IncomingMessage.Invalid(
                reason = "mining.subscribe result requires 3 items [subscriptions, extranonce1, extranonce2_size] (got ${list.size})",
                raw = safeRaw,
                matchedId = id
            )
        }

        val subscriptionsRaw = list[0]
        if (subscriptionsRaw != null && subscriptionsRaw !is List<*>) {
            return IncomingMessage.Invalid(
                reason = "Invalid result[0] subscriptions field (expected array or null, got ${subscriptionsRaw.javaClass.simpleName})",
                raw = safeRaw,
                matchedId = id
            )
        }
        val subscriptions = extractSubscriptionLabels(subscriptionsRaw)

        val ex1Parsed = parseExtranonce1(list[1], "result[1]")
            ?: return IncomingMessage.Invalid(
                reason = describeInvalidExtranonce1(list[1], "result[1]"),
                raw = safeRaw,
                matchedId = id
            )

        val extranonce2Size = parseExtranonce2Size(list[2])
            ?: return IncomingMessage.Invalid(
                reason = "Invalid extranonce2_size at result[2] (expected integer 1..16, got ${list[2]})",
                raw = safeRaw,
                matchedId = id
            )

        return IncomingMessage.SubscribeResponse(
            id = id,
            subscriptions = subscriptions,
            extranonce1 = ex1Parsed.first,
            extranonce2Size = extranonce2Size,
            paddedOddLength = ex1Parsed.second,
            raw = safeRaw
        )
    }

    private fun parseSetExtranonce(params: List<*>?, safeRaw: String): IncomingMessage {
        if (params == null || params.size < 2) {
            return IncomingMessage.Invalid("mining.set_extranonce requires 2 parameters", safeRaw)
        }
        val ex1Parsed = parseExtranonce1(params[0], "params[0]")
            ?: return IncomingMessage.Invalid(describeInvalidExtranonce1(params[0], "params[0]"), safeRaw)
        val ex2Size = parseExtranonce2Size(params[1])
            ?: return IncomingMessage.Invalid("Invalid extranonce2_size in mining.set_extranonce: ${params[1]}", safeRaw)
        return IncomingMessage.SetExtranonce(
            extranonce1 = ex1Parsed.first,
            extranonce2Size = ex2Size,
            paddedOddLength = ex1Parsed.second,
            raw = safeRaw
        )
    }

    /** Returns `(normalizedHex, paddedOddLength)` or `null` if invalid. */
    private fun parseExtranonce1(rawValue: Any?, fieldName: String): Pair<String, Boolean>? {
        if (rawValue !is String) return null
        val trimmed = rawValue.trim()
        val unprefixed = if (trimmed.startsWith("0x", ignoreCase = true)) {
            trimmed.substring(2)
        } else {
            trimmed
        }
        val normalized = HexUtils.normalizeHexString(trimmed, padOddLength = true) ?: return null
        val paddedOdd = unprefixed.length % 2 != 0
        return normalized to paddedOdd
    }

    private fun describeInvalidExtranonce1(rawValue: Any?, fieldName: String): String {
        return if (rawValue !is String) {
            "Invalid extranonce1 at $fieldName (expected hex string, got ${rawValue?.javaClass?.simpleName ?: "null"})"
        } else {
            "extranonce1 is not valid hex ($fieldName='${sanitizeForLog(rawValue.trim(), 64)}')"
        }
    }

    private fun parseExtranonce2Size(rawValue: Any?): Int? {
        val number = rawValue as? Number ?: return null
        val d = number.toDouble()
        if (!d.isFinite() || floor(d) != d) return null
        val value = d.toInt()
        return if (value in 1..16) value else null
    }

    private fun extractSubscriptionLabels(list: List<*>?): List<String> {
        if (list == null) return emptyList()
        val labels = mutableListOf<String>()
        // Flat tuple format: ["mining.notify", "sub_id"]
        if (list.size >= 2 && list[0] is String && list[1] is String) {
            labels.add("${list[0]}:${list[1]}")
            return labels
        }
        // Standard nested tuple format: [["mining.set_difficulty", "id1"], ["mining.notify", "id2"]]
        for (item in list) {
            if (item is List<*> && item.isNotEmpty() && item[0] is String) {
                val method = item[0] as String
                val subId = item.getOrNull(1)?.toString() ?: ""
                labels.add(if (subId.isNotEmpty()) "$method:$subId" else method)
            }
        }
        return labels
    }

    private fun parseRpcId(rawId: Any?): Long? {
        return when (rawId) {
            is Number -> {
                val d = rawId.toDouble()
                if (d.isFinite() && floor(d) == d) d.toLong() else null
            }
            is String -> rawId.trim().toLongOrNull()
            else -> null
        }
    }

    private fun parseSetDifficulty(params: List<*>?, safeRaw: String): IncomingMessage {
        val diff = (params?.firstOrNull() as? Number)?.toDouble()
            ?: return IncomingMessage.Invalid("Invalid mining.set_difficulty param", safeRaw)
        if (!diff.isFinite() || diff <= 0.0) {
            return IncomingMessage.Invalid("Difficulty must be positive and finite", safeRaw)
        }
        return IncomingMessage.SetDifficulty(diff, safeRaw)
    }

    private fun parseNotify(params: List<*>?, safeRaw: String): IncomingMessage {
        if (params == null || params.size < 9) {
            return IncomingMessage.Invalid("mining.notify requires 9 parameters", safeRaw)
        }
        val jobId = (params[0] as? String)?.takeIf { it.isNotBlank() && it.length <= 128 }
            ?: return IncomingMessage.Invalid("Invalid job_id", safeRaw)
        val prevHash = (params[1] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid prevhash", safeRaw)
        val coinb1 = (params[2] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid coinb1", safeRaw)
        val coinb2 = (params[3] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid coinb2", safeRaw)
        val rawBranch = params[4] as? List<*>
            ?: return IncomingMessage.Invalid("Invalid merkle_branch", safeRaw)
        val version = (params[5] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid version", safeRaw)
        val nBits = (params[6] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid nbits", safeRaw)
        val nTime = (params[7] as? String)?.trim()?.lowercase()
            ?: return IncomingMessage.Invalid("Invalid ntime", safeRaw)
        val cleanJobs = params[8] as? Boolean ?: false

        if (!HexUtils.isValidHex(prevHash, 32)) {
            return IncomingMessage.Invalid("prevhash must be 32-byte hex", safeRaw)
        }
        if (!HexUtils.isValidHex(coinb1) || !HexUtils.isValidHex(coinb2)) {
            return IncomingMessage.Invalid("coinbase parts must be valid even-length hex", safeRaw)
        }
        val branches = rawBranch.mapNotNull { (it as? String)?.trim()?.lowercase() }
        if (branches.size != rawBranch.size || branches.any { !HexUtils.isValidHex(it, 32) }) {
            return IncomingMessage.Invalid("Invalid merkle_branch hex element", safeRaw)
        }
        if (!HexUtils.isValidHex(version, 4) || !HexUtils.isValidHex(nBits, 4) || !HexUtils.isValidHex(nTime, 4)) {
            return IncomingMessage.Invalid("version, nbits, and ntime must be 4-byte hex", safeRaw)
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
            cleanJobs = cleanJobs,
            raw = safeRaw
        )
    }

    private fun parseError(errorField: Any?): String? {
        return when (errorField) {
            null -> null
            is String -> errorField.trim().takeIf { it.isNotEmpty() }
            is List<*> -> {
                if (errorField.isEmpty()) {
                    null
                } else {
                    val rawCode = errorField.getOrNull(0)
                    val codeStr = when (rawCode) {
                        is Number -> {
                            val d = rawCode.toDouble()
                            if (d.isFinite() && floor(d) == d) d.toLong().toString() else rawCode.toString()
                        }
                        else -> rawCode?.toString()
                    }
                    val msg = errorField.getOrNull(1)?.toString()?.trim()
                    when {
                        !msg.isNullOrEmpty() && !codeStr.isNullOrEmpty() -> "[$codeStr] $msg"
                        !msg.isNullOrEmpty() -> msg
                        else -> errorField.toString()
                    }
                }
            }
            else -> errorField.toString().trim().takeIf { it.isNotEmpty() }
        }
    }

    fun sanitizeForLog(
        raw: String,
        maxChars: Int = 240,
        sensitiveValues: List<String> = emptyList()
    ): String {
        var cleaned = raw
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
        for (secret in sensitiveValues) {
            if (secret.length >= 2 && secret != "x") {
                cleaned = cleaned.replace(secret, "[REDACTED]")
            }
        }
        return if (cleaned.length > maxChars) {
            cleaned.take(maxChars) + "..."
        } else {
            cleaned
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
        extranonce2Size: Int,
        sessionEpoch: Long = 0L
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
            extranonce2Size = extranonce2Size,
            sessionEpoch = sessionEpoch
        )
    }
}
