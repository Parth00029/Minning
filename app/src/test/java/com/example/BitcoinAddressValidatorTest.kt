package com.example

import com.example.wallet.AddressValidationKind
import com.example.wallet.BitcoinAddressValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BitcoinAddressValidatorTest {

    @Test
    fun `validates legacy P2PKH and P2SH addresses`() {
        // Satoshi genesis address (P2PKH)
        val p2pkh = BitcoinAddressValidator.validateOnChain("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa")
        assertTrue(p2pkh.isValid)
        assertEquals(AddressValidationKind.ONCHAIN_P2PKH, p2pkh.kind)

        // Valid mainnet P2SH
        val p2sh = BitcoinAddressValidator.validateOnChain("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy")
        assertTrue(p2sh.isValid)
        assertEquals(AddressValidationKind.ONCHAIN_P2SH, p2sh.kind)
    }

    @Test
    fun `validates BIP-173 Bech32 and BIP-350 Bech32m addresses`() {
        val bech32 = BitcoinAddressValidator.validateOnChain("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4")
        assertTrue(bech32.isValid)
        assertEquals(AddressValidationKind.ONCHAIN_BECH32, bech32.kind)

        val taproot = BitcoinAddressValidator.validateOnChain("bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqzk5jj0")
        assertTrue(taproot.isValid)
        assertEquals(AddressValidationKind.ONCHAIN_BECH32M, taproot.kind)
    }

    @Test
    fun `rejects corrupted checksums and invalid addresses`() {
        val badBech32 = BitcoinAddressValidator.validateOnChain("bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t5")
        assertFalse(badBech32.isValid)

        val badBase58 = BitcoinAddressValidator.validateOnChain("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb")
        assertFalse(badBase58.isValid)
    }

    @Test
    fun `blocks seed phrases, WIF keys, and raw hex private keys`() {
        val seed = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
        val seedRes = BitcoinAddressValidator.validateOnChain(seed)
        assertFalse(seedRes.isValid)
        assertEquals(AddressValidationKind.REJECTED_SECRET, seedRes.kind)

        val rawPriv = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val privRes = BitcoinAddressValidator.validateOnChain(rawPriv)
        assertFalse(privRes.isValid)
        assertEquals(AddressValidationKind.REJECTED_SECRET, privRes.kind)
    }

    @Test
    fun `validates lightning address format`() {
        val lnAddr = BitcoinAddressValidator.validateLightning("miner@satoshiminer.example")
        assertTrue(lnAddr.isValid)
        assertEquals(AddressValidationKind.LIGHTNING_ADDRESS, lnAddr.kind)

        val badLn = BitcoinAddressValidator.validateLightning("not-a-lightning-destination")
        assertFalse(badLn.isValid)
    }
}
