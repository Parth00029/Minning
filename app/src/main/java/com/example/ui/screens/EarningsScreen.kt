package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.EarningsRecordEntity
import com.example.data.PayoutRecordEntity
import com.example.ui.Formatters
import com.example.ui.SatoshiMinerUiState
import com.example.ui.components.MetricCell
import com.example.ui.components.MinerCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.BitcoinAmber
import com.example.ui.theme.BitcoinAmberBright
import com.example.ui.theme.BitcoinAmberDim
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusEmeraldContainer
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun EarningsScreen(
    state: SatoshiMinerUiState,
    onRecordEarning: (String, String, String, String) -> String?,
    onRecordPayout: (String, String, String, String, String) -> String?,
    onVerifyPayoutTx: (PayoutRecordEntity) -> Unit,
    onDeleteEarning: (EarningsRecordEntity) -> Unit,
    onDeletePayout: (PayoutRecordEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddEarningDialog by remember { mutableStateOf(false) }
    var showAddPayoutDialog by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // High-precision Satoshi balance ledger
            item {
                MinerCard(borderColor = BitcoinAmber.copy(alpha = 0.35f)) {
                    SectionHeader(
                        title = stringResource(R.string.section_earnings_overview),
                        icon = Icons.Outlined.AccountBalanceWallet
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "CURRENT SATOSHI BALANCE",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = Formatters.formatSats(state.currentSatoshiBalance),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontFamily = JetBrainsMonoFontFamily
                        ),
                        color = BitcoinAmberBright
                    )
                    Text(
                        text = Formatters.formatSatsAsBtc(state.currentSatoshiBalance),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = HairlineBorder
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCell(
                            label = "Total Earned",
                            value = Formatters.formatSats(state.totalEarnedSats),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Pending Balance",
                            value = Formatters.formatSats(state.pendingSats),
                            accentColor = StatusAmber,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCell(
                            label = "Withdrawable",
                            value = Formatters.formatSats(state.withdrawableSats),
                            accentColor = StatusEmerald,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Total Paid",
                            value = Formatters.formatSats(state.confirmedPaidSats),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { showAddEarningDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BitcoinAmber,
                                contentColor = ObsidianBlack
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("log_pool_credit_button")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_record_earning), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showAddPayoutDialog = true },
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("log_payout_button")
                        ) {
                            Icon(
                                Icons.Outlined.Payments,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.action_record_payout),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Pool Payout Policy Transparency Card
            item {
                val activePool = state.activePool
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_payout_policy),
                        icon = Icons.Outlined.Bolt
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (activePool == null) {
                        Text(
                            text = "No mining pool selected. SatoshiMiner enforces zero internal minimum balance — actual payout thresholds depend strictly on your configured pool.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MetricCell(
                                label = "Rail",
                                value = if (activePool.supportsLightning) "Lightning + On-chain" else activePool.payoutMethod,
                                accentColor = if (activePool.supportsLightning) StatusEmerald else BitcoinAmberBright,
                                modifier = Modifier.weight(1f)
                            )
                            MetricCell(
                                label = "Pool Threshold",
                                value = if (activePool.minPayoutSats > 0L) Formatters.formatSats(activePool.minPayoutSats) else "Not specified",
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Reward method: ${activePool.rewardMethod}. Internal app minimum: 0 sat (no artificial lock).",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        if (!activePool.supportsLightning) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        Icons.Outlined.Info,
                                        contentDescription = null,
                                        tint = StatusAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "This pool profile is not marked as Lightning-enabled. Micro-payouts below the pool's on-chain threshold remain pending at the pool.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Payout History
            item {
                SectionHeader(
                    title = stringResource(R.string.section_payout_history),
                    icon = Icons.Outlined.Payments
                )
            }
            if (state.payouts.isEmpty()) {
                item {
                    MinerCard {
                        Text(
                            text = "No payouts recorded yet. Shares are not guaranteed Bitcoin payouts; confirmed pool payments appear here and can be verified on-chain via mempool.space.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(state.payouts, key = { "payout_${it.id}" }) { payout ->
                    val isVerifying = state.verifyingPayoutId == payout.id
                    MinerCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = Formatters.formatSats(payout.amountSats),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        color = if (payout.verifiedOnChain) StatusEmeraldContainer else BitcoinAmberDim,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = if (payout.verifiedOnChain) "VERIFIED" else payout.status,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (payout.verifiedOnChain) StatusEmerald else BitcoinAmberBright,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${payout.poolName} • ${payout.rail} • ${Formatters.formatDateTime(payout.timestampMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Text(
                                    text = payout.destination,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (payout.txid.isNotBlank()) {
                                    Text(
                                        text = "TXID: ${payout.txid}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (payout.verificationNote.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = payout.verificationNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (payout.verifiedOnChain) StatusEmerald else TextSecondary
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeletePayout(payout) },
                                modifier = Modifier.testTag("delete_payout_${payout.id}")
                            ) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete payout record",
                                    tint = TextTertiary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        if (payout.rail == "ONCHAIN" && payout.txid.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { onVerifyPayoutTx(payout) },
                                enabled = !isVerifying,
                                border = BorderStroke(1.dp, BitcoinAmber.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("verify_tx_${payout.id}")
                            ) {
                                if (isVerifying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = BitcoinAmber
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (payout.verifiedOnChain) Icons.Outlined.CheckCircle else Icons.Outlined.Verified,
                                        contentDescription = null,
                                        tint = BitcoinAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_verify_tx), color = BitcoinAmberBright)
                            }
                        }
                    }
                }
            }

            // Earnings Credits History
            item {
                Spacer(modifier = Modifier.height(4.dp))
                SectionHeader(title = "Pool-Reported Credits (${state.earnings.size})")
            }
            if (state.earnings.isEmpty()) {
                item {
                    MinerCard {
                        Text(
                            text = "0 sat credited. This app never invents a fixed Satoshi reward per share — log exact credited amounts reported by your mining pool dashboard.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(state.earnings, key = { "earn_${it.id}" }) { rec ->
                    MinerCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${Formatters.formatSats(rec.amountSats)} • ${rec.status}",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = if (rec.status == "WITHDRAWABLE") StatusEmerald else StatusAmber
                                )
                                Text(
                                    text = "${rec.poolName} • ${rec.sourceNote} • ${Formatters.formatDateTime(rec.timestampMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            IconButton(onClick = { onDeleteEarning(rec) }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete earnings entry",
                                    tint = TextTertiary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddEarningDialog) {
        RecordEarningDialog(
            defaultPoolName = state.activePool?.name ?: "",
            onDismiss = { showAddEarningDialog = false },
            onSave = { pool, sats, status, note ->
                val err = onRecordEarning(pool, sats, status, note)
                if (err == null) showAddEarningDialog = false
                err
            }
        )
    }

    if (showAddPayoutDialog) {
        RecordPayoutDialog(
            defaultPoolName = state.activePool?.name ?: "",
            defaultOnChain = state.settings.onChainAddress,
            defaultLightning = state.settings.lightningDestination,
            onDismiss = { showAddPayoutDialog = false },
            onSave = { pool, sats, rail, dest, txid ->
                val err = onRecordPayout(pool, sats, rail, dest, txid)
                if (err == null) showAddPayoutDialog = false
                err
            }
        )
    }
}

@Composable
private fun RecordEarningDialog(
    defaultPoolName: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> String?
) {
    var poolName by remember { mutableStateOf(defaultPoolName) }
    var amountSats by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("PENDING") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Pool-Credited Earnings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter exact Satoshis reported by your mining pool accounting dashboard.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = poolName,
                    onValueChange = { poolName = it },
                    label = { Text("Pool Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountSats,
                    onValueChange = { amountSats = it.filter { c -> c.isDigit() } },
                    label = { Text("Amount (Satoshis)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("earning_sats_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("PENDING", "WITHDRAWABLE").forEach { option ->
                        FilterChip(
                            selected = status == option,
                            onClick = { status = option },
                            label = { Text(option) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BitcoinAmberDim,
                                selectedLabelColor = BitcoinAmberBright
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Reference / Period Note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = StatusCrimson)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { error = onSave(poolName, amountSats, status, note) },
                modifier = Modifier.testTag("save_earning_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun RecordPayoutDialog(
    defaultPoolName: String,
    defaultOnChain: String,
    defaultLightning: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> String?
) {
    var poolName by remember { mutableStateOf(defaultPoolName) }
    var rail by remember { mutableStateOf(if (defaultLightning.isNotBlank()) "LIGHTNING" else "ONCHAIN") }
    var amountSats by remember { mutableStateOf("") }
    var destination by remember {
        mutableStateOf(if (rail == "LIGHTNING") defaultLightning else defaultOnChain)
    }
    var txid by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Payout Record") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "This records an external pool payout for verification. No funds are sent by this app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ONCHAIN", "LIGHTNING").forEach { option ->
                        FilterChip(
                            selected = rail == option,
                            onClick = {
                                rail = option
                                destination = if (option == "LIGHTNING") defaultLightning else defaultOnChain
                            },
                            label = { Text(option) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BitcoinAmberDim,
                                selectedLabelColor = BitcoinAmberBright
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = poolName,
                    onValueChange = { poolName = it },
                    label = { Text("Pool Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountSats,
                    onValueChange = { amountSats = it.filter { c -> c.isDigit() } },
                    label = { Text("Amount (Satoshis)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = destination,
                    onValueChange = { destination = it },
                    label = { Text(if (rail == "LIGHTNING") "Lightning Destination" else "On-chain Address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (rail == "ONCHAIN") {
                    OutlinedTextField(
                        value = txid,
                        onValueChange = { txid = it },
                        label = { Text("Transaction ID (64-hex, optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = StatusCrimson)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { error = onSave(poolName, amountSats, rail, destination, txid) },
                modifier = Modifier.testTag("save_payout_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
