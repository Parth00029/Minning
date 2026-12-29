package com.example.wallet

import java.security.MessageDigest

enum class AddressValidationKind(val displayName: String) {
    ONCHAIN_P2PKH("Legacy P2PKH (Base58Check)"),
    ONCHAIN_P2SH("Script P2SH (Base58Check)"),
    ONCHAIN_BECH32("Native SegWit v0 (Bech32)"),
    ONCHAIN_BECH32M("Taproot v1 (Bech32m)"),
    LIGHTNING_BOLT11("Lightning Invoice (BOLT11)"),
    LIGHTNING_ADDRESS("Lightning Address"),
    REJECTED_SECRET("Blocked Sensitive Secret"),
    INVALID("Invalid Destination")
}

data class AddressValidationResult(
    val isValid: Boolean,
    val kind: AddressValidationKind,
    val message: String,
    val network: String? = null
)

/**
 * Pure-Kotlin cryptographic validator for Bitcoin on-chain addresses (Base58Check, Bech32, Bech32m)
 * and Lightning payout destinations (BOLT11 invoices, Lightning Addresses).
 * Actively refuses seed phrases, WIF private keys, and raw 64-hex private keys.
 */
object BitcoinAddressValidator {

    private const val BASE58_ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private const val BECH32_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private const val BECH32M_CONST = 0x2bc830a3
    private val LIGHTNING_ADDR_REGEX = Regex("^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$")
    private val HEX_64_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun validateOnChain(rawInput: String): AddressValidationResult {
        val input = rawInput.trim()
        if (input.isEmpty()) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Address cannot be empty.")
        }
        checkForbiddenSecret(input)?.let { return it }

        val lower = input.lowercase()
        if (lower.startsWith("bc1") || lower.startsWith("tb1") || lower.startsWith("bcrt1")) {
            return validateBech32OrBech32m(input)
        }
        if (input.startsWith("1") || input.startsWith("3") || input.startsWith("m") ||
            input.startsWith("n") || input.startsWith("2")
        ) {
            return validateBase58Check(input)
        }
        return AddressValidationResult(
            false,
            AddressValidationKind.INVALID,
            "Unrecognized Bitcoin address prefix (expected 1, 3, bc1q, bc1p, or testnet equivalent)."
        )
    }

    fun validateLightning(rawInput: String): AddressValidationResult {
        val input = rawInput.trim()
        if (input.isEmpty()) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Lightning destination cannot be empty.")
        }
        checkForbiddenSecret(input)?.let { return it }

        if (input.contains("@")) {
            return if (LIGHTNING_ADDR_REGEX.matches(input) && input.length <= 254) {
                AddressValidationResult(
                    true,
                    AddressValidationKind.LIGHTNING_ADDRESS,
                    "Lightning Address syntax verified (format check only).",
                    network = "Lightning"
                )
            } else {
                AddressValidationResult(
                    false,
                    AddressValidationKind.INVALID,
                    "Invalid Lightning Address format (expected user@domain.com)."
                )
            }
        }

        val lower = input.lowercase()
        val network = when {
            lower.startsWith("lnbc") -> "Mainnet"
            lower.startsWith("lntb") -> "Testnet"
            lower.startsWith("lnbcrt") -> "Regtest"
            else -> null
        }
        if (network == null) {
            return AddressValidationResult(
                false,
                AddressValidationKind.INVALID,
                "Expected a BOLT11 invoice (lnbc.../lntb...) or Lightning Address (user@domain)."
            )
        }
        if (lower.length < 20 || lower.length > 2048 || !lower.contains("1")) {
            return AddressValidationResult(
                false,
                AddressValidationKind.INVALID,
                "BOLT11 invoice appears truncated or missing separator."
            )
        }
        val bechResult = verifyBolt11Checksum(lower)
        return if (bechResult) {
            AddressValidationResult(
                true,
                AddressValidationKind.LIGHTNING_BOLT11,
                "BOLT11 $network invoice checksum verified.",
                network = network
            )
        } else {
            AddressValidationResult(
                false,
                AddressValidationKind.INVALID,
                "BOLT11 invoice Bech32 checksum mismatch."
            )
        }
    }

    private fun checkForbiddenSecret(input: String): AddressValidationResult? {
        val words = input.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size in listOf(12, 15, 18, 21, 24) && words.all { it.all { c -> c.isLetter() } }) {
            return AddressValidationResult(
                false,
                AddressValidationKind.REJECTED_SECRET,
                "Blocked: looks like a seed/recovery phrase. Never enter recovery phrases here."
            )
        }
        if (input.length in 51..52 && (input.startsWith("5") || input.startsWith("K") || input.startsWith("L"))) {
            return AddressValidationResult(
                false,
                AddressValidationKind.REJECTED_SECRET,
                "Blocked: looks like a WIF private key. Only public payout addresses are allowed."
            )
        }
        if (HEX_64_REGEX.matches(input)) {
            return AddressValidationResult(
                false,
                AddressValidationKind.REJECTED_SECRET,
                "Blocked: looks like a raw 256-bit private key or hash. Enter a public Bitcoin address."
            )
        }
        return null
    }

    private fun validateBase58Check(input: String): AddressValidationResult {
        if (input.length !in 25..35) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Base58 address length out of range.")
        }
        val decoded = decodeBase58(input)
            ?: return AddressValidationResult(false, AddressValidationKind.INVALID, "Address contains invalid Base58 characters.")
        if (decoded.size != 25) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Decoded address must be 25 bytes.")
        }
        val payload = decoded.copyOfRange(0, 21)
        val checksum = decoded.copyOfRange(21, 25)
        val computed = doubleSha256(payload).copyOfRange(0, 4)
        if (!checksum.contentEquals(computed)) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Base58Check checksum failed.")
        }
        val version = payload[0].toInt() and 0xFF
        return when (version) {
            0x00 -> AddressValidationResult(true, AddressValidationKind.ONCHAIN_P2PKH, "Valid mainnet P2PKH address.", "Mainnet")
            0x05 -> AddressValidationResult(true, AddressValidationKind.ONCHAIN_P2SH, "Valid mainnet P2SH address.", "Mainnet")
            0x6F -> AddressValidationResult(true, AddressValidationKind.ONCHAIN_P2PKH, "Valid testnet P2PKH address.", "Testnet")
            0xC4 -> AddressValidationResult(true, AddressValidationKind.ONCHAIN_P2SH, "Valid testnet P2SH address.", "Testnet")
            else -> AddressValidationResult(false, AddressValidationKind.INVALID, "Unsupported Base58 version byte: $version")
        }
    }

    private fun validateBech32OrBech32m(input: String): AddressValidationResult {
        val hasLower = input.any { it.isLowerCase() }
        val hasUpper = input.any { it.isUpperCase() }
        if (hasLower && hasUpper) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Bech32 address cannot mix upper and lower case.")
        }
        val lower = input.lowercase()
        val sep = lower.lastIndexOf('1')
        if (sep < 1 || sep + 7 > lower.length || lower.length > 90) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Invalid Bech32 separator or length.")
        }
        val hrp = lower.substring(0, sep)
        val network = when (hrp) {
            "bc" -> "Mainnet"
            "tb" -> "Testnet"
            "bcrt" -> "Regtest"
            else -> return AddressValidationResult(false, AddressValidationKind.INVALID, "Unsupported Bech32 HRP '$hrp'.")
        }
        val dataPart = lower.substring(sep + 1)
        val values = IntArray(dataPart.length)
        for (i in dataPart.indices) {
            val idx = BECH32_CHARSET.indexOf(dataPart[i])
            if (idx == -1) {
                return AddressValidationResult(false, AddressValidationKind.INVALID, "Invalid Bech32 character '${dataPart[i]}'.")
            }
            values[i] = idx
        }
        val polymod = bech32Polymod(hrpExpand(hrp) + values)
        val isBech32 = polymod == 1
        val isBech32m = polymod == BECH32M_CONST
        if (!isBech32 && !isBech32m) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Bech32/Bech32m checksum failed.")
        }
        val witnessVersion = values[0]
        if (witnessVersion !in 0..16) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Invalid witness version $witnessVersion.")
        }
        if (witnessVersion == 0 && !isBech32) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Witness v0 must use Bech32 checksum.")
        }
        if (witnessVersion >= 1 && !isBech32m) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Witness v$witnessVersion must use Bech32m checksum.")
        }
        val payload5 = values.copyOfRange(1, values.size - 6)
        val program = convertBits(payload5, 5, 8, false)
            ?: return AddressValidationResult(false, AddressValidationKind.INVALID, "Invalid witness program padding.")
        if (program.size !in 2..40) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Invalid witness program length (${program.size}).")
        }
        if (witnessVersion == 0 && program.size != 20 && program.size != 32) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "SegWit v0 program must be 20 or 32 bytes.")
        }
        if (witnessVersion == 1 && program.size != 32) {
            return AddressValidationResult(false, AddressValidationKind.INVALID, "Taproot v1 program must be 32 bytes.")
        }

        return if (witnessVersion == 0) {
            AddressValidationResult(true, AddressValidationKind.ONCHAIN_BECH32, "Valid $network SegWit v0 address.", network)
        } else {
            AddressValidationResult(true, AddressValidationKind.ONCHAIN_BECH32M, "Valid $network Taproot v$witnessVersion address.", network)
        }
    }

    private fun verifyBolt11Checksum(lower: String): Boolean {
        val sep = lower.lastIndexOf('1')
        if (sep < 4 || sep + 7 > lower.length) return false
        val hrp = lower.substring(0, sep)
        val dataPart = lower.substring(sep + 1)
        val values = IntArray(dataPart.length)
        for (i in dataPart.indices) {
            val idx = BECH32_CHARSET.indexOf(dataPart[i])
            if (idx == -1) return false
            values[i] = idx
        }
        return bech32Polymod(hrpExpand(hrp) + values) == 1
    }

    private fun hrpExpand(hrp: String): IntArray {
        val out = IntArray(hrp.length * 2 + 1)
        for (i in hrp.indices) {
            out[i] = hrp[i].code ushr 5
            out[i + hrp.length + 1] = hrp[i].code and 31
        }
        out[hrp.length] = 0
        return out
    }

    private fun bech32Polymod(values: IntArray): Int {
        val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) {
                if (((top ushr i) and 1) != 0) {
                    chk = chk xor gen[i]
                }
            }
        }
        return chk
    }

    private fun convertBits(data: IntArray, fromBits: Int, toBits: Int, pad: Boolean): ByteArray? {
        var acc = 0
        var bits = 0
        val out = ArrayList<Byte>()
        val maxv = (1 shl toBits) - 1
        for (value in data) {
            if (value < 0 || (value ushr fromBits) != 0) return null
            acc = (acc shl fromBits) or value
            bits += fromBits
            while (bits >= toBits) {
                bits -= toBits
                out.add(((acc ushr bits) and maxv).toByte())
            }
        }
        if (pad) {
            if (bits > 0) out.add(((acc shl (toBits - bits)) and maxv).toByte())
        } else if (bits >= fromBits || ((acc shl (toBits - bits)) and maxv) != 0) {
            return null
        }
        return out.toByteArray()
    }

    private fun decodeBase58(input: String): ByteArray? {
        if (input.isEmpty()) return null
        val input58 = IntArray(input.length)
        for (i in input.indices) {
            val idx = BASE58_ALPHABET.indexOf(input[i])
            if (idx == -1) return null
            input58[i] = idx
        }
        var zeros = 0
        while (zeros < input58.size && input58[zeros] == 0) zeros++
        val decoded = ByteArray(input.length)
        var outputStart = decoded.size
        var inputStart = zeros
        while (inputStart < input58.size) {
            var remainder = 0
            for (i in inputStart until input58.size) {
                val digit = input58[i]
                val temp = remainder * 58 + digit
                input58[i] = temp / 256
                remainder = temp % 256
            }
            decoded[--outputStart] = remainder.toByte()
            if (input58[inputStart] == 0) inputStart++
        }
        while (outputStart < decoded.size && decoded[outputStart].toInt() == 0) outputStart++
        return decoded.copyOfRange(outputStart - zeros, decoded.size)
    }

    private fun doubleSha256(data: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val first = md.digest(data)
        md.reset()
        return md.digest(first)
    }
}
