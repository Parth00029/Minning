package com.example.network

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class TxVerificationResult(
    val txid: String,
    val verified: Boolean,
    val confirmed: Boolean,
    val blockHeight: Long?,
    val feeSats: Long?,
    val message: String
)

/**
 * Verifies on-chain Bitcoin payout transaction IDs directly against the public mempool.space
 * HTTPS API. Strictly read-only, never transmits private credentials.
 */
class MempoolVerifier {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    private val txidRegex = Regex("^[0-9a-fA-F]{64}$")

    suspend fun verifyTransaction(rawTxid: String): TxVerificationResult = withContext(Dispatchers.IO) {
        val txid = rawTxid.trim().lowercase()
        if (!txidRegex.matches(txid)) {
            return@withContext TxVerificationResult(
                txid = txid,
                verified = false,
                confirmed = false,
                blockHeight = null,
                feeSats = null,
                message = "TXID must be a 64-character hexadecimal hash."
            )
        }

        val request = Request.Builder()
            .url("https://mempool.space/api/tx/$txid")
            .header("Accept", "application/json")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    return@withContext TxVerificationResult(
                        txid = txid,
                        verified = false,
                        confirmed = false,
                        blockHeight = null,
                        feeSats = null,
                        message = "Transaction not found on mempool.space."
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext TxVerificationResult(
                        txid = txid,
                        verified = false,
                        confirmed = false,
                        blockHeight = null,
                        feeSats = null,
                        message = "Verification API returned HTTP ${response.code}."
                    )
                }
                val body = response.body?.string() ?: ""
                val json = mapAdapter.fromJson(body) ?: emptyMap()
                val statusMap = json["status"] as? Map<*, *>
                val confirmed = statusMap?.get("confirmed") as? Boolean ?: false
                val blockHeight = (statusMap?.get("block_height") as? Number)?.toLong()
                val feeSats = (json["fee"] as? Number)?.toLong()
                TxVerificationResult(
                    txid = txid,
                    verified = true,
                    confirmed = confirmed,
                    blockHeight = blockHeight,
                    feeSats = feeSats,
                    message = if (confirmed) {
                        "Confirmed on-chain at block #${blockHeight ?: "?"}"
                    } else {
                        "Seen in mempool (unconfirmed)"
                    }
                )
            }
        } catch (e: Exception) {
            TxVerificationResult(
                txid = txid,
                verified = false,
                confirmed = false,
                blockHeight = null,
                feeSats = null,
                message = "Network lookup failed: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }
}
