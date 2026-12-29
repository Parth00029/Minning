package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PoolConfigEntity
import com.example.mining.MiningStatus
import com.example.ui.Formatters
import com.example.ui.SatoshiMinerUiState
import com.example.ui.components.MinerCard
import com.example.ui.components.MiningStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.theme.BitcoinAmber
import com.example.ui.theme.BitcoinAmberBright
import com.example.ui.theme.BitcoinAmberDim
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusCyan
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun PoolScreen(
    state: SatoshiMinerUiState,
    onSelectPool: (Long) -> Unit,
    onConnectPool: (PoolConfigEntity) -> Unit,
    onDisconnectPool: () -> Unit,
    onSavePool: (Long, String, String, String, Boolean, String, String?, String, String, String, Boolean, String) -> String?,
    onDeletePool: (PoolConfigEntity) -> Unit,
    onRunSelfTest: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var editingPool by remember { mutableStateOf<PoolConfigEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header & Add Pool Button
            item {
                MinerCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.section_pool_profiles),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            MiningStatusBadge(status = state.miningStatus)
                        }
                        Button(
                            onClick = {
                                editingPool = null
                                showEditor = true
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BitcoinAmber,
                                contentColor = ObsidianBlack
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("add_pool_button")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add Pool")
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Credentials are never hardcoded. Pool passwords are encrypted with Android Keystore AES-256-GCM before storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            // Pool List
            if (state.pools.isEmpty()) {
                item {
                    MinerCard {
                        Text(
                            text = "No Stratum V1 pools added yet. Tap Add Pool to enter your pool hostname, port, TLS preference, and worker username.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(state.pools, key = { "pool_${it.id}" }) { pool ->
                    val isActive = state.activePool?.id == pool.id
                    val isConnected = isActive && (
                        state.miningStatus == MiningStatus.CONNECTED ||
                            state.miningStatus == MiningStatus.MINING_ACTIVE ||
                            state.miningStatus == MiningStatus.AUTHENTICATING ||
                            state.miningStatus == MiningStatus.RECONNECTING
                        )
                    MinerCard(
                        borderColor = if (isActive) BitcoinAmber else HairlineBorder,
                        modifier = Modifier.clickable { onSelectPool(pool.id) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = pool.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (isActive) BitcoinAmberBright else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (pool.useTls) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Icon(
                                            Icons.Outlined.Lock,
                                            contentDescription = "TLS enabled",
                                            tint = StatusEmerald,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${pool.host}:${pool.port}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                                Text(
                                    text = "Worker: ${pool.workerUsername}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (pool.supportsLightning || pool.minPayoutSats > 0L) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = buildString {
                                            if (pool.supportsLightning) append("Lightning supported") else append(pool.payoutMethod)
                                            if (pool.minPayoutSats > 0L) append(" • Min ${Formatters.formatSats(pool.minPayoutSats)}")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (pool.supportsLightning) StatusEmerald else TextSecondary
                                    )
                                }
                            }
                            Row {
                                IconButton(
                                    onClick = {
                                        editingPool = pool
                                        showEditor = true
                                    },
                                    modifier = Modifier.testTag("edit_pool_${pool.id}")
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "Edit pool", modifier = Modifier.size(20.dp))
                                }
                                IconButton(
                                    onClick = { onDeletePool(pool) },
                                    modifier = Modifier.testTag("delete_pool_${pool.id}")
                                ) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete pool",
                                        tint = TextTertiary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (isConnected) {
                                OutlinedButton(
                                    onClick = onDisconnectPool,
                                    border = BorderStroke(1.dp, StatusCrimson.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("disconnect_pool_${pool.id}")
                                ) {
                                    Text(stringResource(R.string.action_disconnect_pool), color = StatusCrimson)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onConnectPool(pool) },
                                    border = BorderStroke(1.dp, BitcoinAmber.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("connect_pool_${pool.id}")
                                ) {
                                    Icon(Icons.Outlined.Lan, contentDescription = null, tint = BitcoinAmber, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_connect_pool), color = BitcoinAmberBright)
                                }
                            }
                            if (!isActive) {
                                TextButton(
                                    onClick = { onSelectPool(pool.id) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Set Active", color = TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            // SHA-256d Cryptographic Vector Self-Test
            item {
                val res = state.selfTestResult
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_sha256_selftest),
                        icon = Icons.Outlined.Science
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Verifies our midstate SHA-256d engine and target comparator against Bitcoin Genesis Block #0 (2009-01-03).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRunSelfTest,
                        border = BorderStroke(1.dp, BitcoinAmber.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("run_selftest_button")
                    ) {
                        Text(stringResource(R.string.action_run_selftest), color = BitcoinAmberBright)
                    }
                    if (res != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (res.passed) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = if (res.passed) StatusEmerald else StatusCrimson,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (res.passed) {
                                    "PASSED in ${String.format("%.2f", res.durationMs)} ms"
                                } else {
                                    "FAILED — digest mismatch"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (res.passed) StatusEmerald else StatusCrimson
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Computed: ${res.computedHash}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        Text(
                            text = "Expected: ${res.expectedHash}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary
                        )
                    }
                }
            }

            // Live Stratum Protocol Log Console
            item {
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_stratum_console),
                        icon = Icons.Outlined.Terminal,
                        trailing = {
                            if (state.logs.isNotEmpty()) {
                                TextButton(
                                    onClick = onClearLogs,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(stringResource(R.string.action_clear_logs), color = TextSecondary)
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBlack)
                            .padding(12.dp)
                    ) {
                        if (state.logs.isEmpty()) {
                            Text(
                                text = "Stratum V1 TX/RX logs appear here when connecting to a pool or running the self-test.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                state.logs.takeLast(30).reversed().forEach { entry ->
                                    val dirColor = when (entry.direction) {
                                        "TX" -> BitcoinAmber
                                        "RX" -> StatusCyan
                                        "ERR" -> StatusCrimson
                                        else -> StatusEmerald
                                    }
                                    Text(
                                        text = "[${Formatters.formatTime(entry.timestampMs)}] ${entry.direction}  ${entry.message}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Normal
                                        ),
                                        color = dirColor
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        PoolEditorDialog(
            initial = editingPool,
            onDismiss = { showEditor = false },
            onSave = { id, name, host, port, tls, worker, pw, payoutMethod, minPayout, rewardMethod, ln, notes ->
                val err = onSavePool(id, name, host, port, tls, worker, pw, payoutMethod, minPayout, rewardMethod, ln, notes)
                if (err == null) showEditor = false
                err
            }
        )
    }
}

@Composable
private fun PoolEditorDialog(
    initial: PoolConfigEntity?,
    onDismiss: () -> Unit,
    onSave: (Long, String, String, String, Boolean, String, String?, String, String, String, Boolean, String) -> String?
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf(initial?.port?.toString() ?: "3333") }
    var useTls by remember { mutableStateOf(initial?.useTls ?: false) }
    var worker by remember { mutableStateOf(initial?.workerUsername ?: "") }
    var password by remember { mutableStateOf("") }
    var payoutMethod by remember { mutableStateOf(initial?.payoutMethod ?: "ONCHAIN") }
    var supportsLn by remember { mutableStateOf(initial?.supportsLightning ?: false) }
    var minPayoutSats by remember {
        mutableStateOf(if ((initial?.minPayoutSats ?: 0L) > 0L) initial!!.minPayoutSats.toString() else "")
    }
    var rewardMethod by remember { mutableStateOf(initial?.rewardMethod ?: "FPPS / PPLNS") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Stratum V1 Pool" else "Edit Pool Profile") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Pool Label") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pool_name_input")
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Stratum Hostname (no stratum+tcp://)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pool_host_input")
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { c -> c.isDigit() } },
                    label = { Text("Port (e.g., 3333)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pool_port_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Use TLS / SSL (stratum+ssl)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = useTls, onCheckedChange = { useTls = it })
                }
                OutlinedTextField(
                    value = worker,
                    onValueChange = { worker = it },
                    label = { Text("Worker Username / Address.worker") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pool_worker_input")
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(if (initial == null) "Worker Password (optional, default x)" else "New Password (leave blank to keep)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ONCHAIN", "LIGHTNING", "HYBRID").forEach { method ->
                        FilterChip(
                            selected = payoutMethod == method,
                            onClick = {
                                payoutMethod = method
                                if (method == "LIGHTNING" || method == "HYBRID") supportsLn = true
                            },
                            label = { Text(method, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = BitcoinAmberDim,
                                selectedLabelColor = BitcoinAmberBright
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pool supports Lightning payouts", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = supportsLn, onCheckedChange = { supportsLn = it })
                }
                OutlinedTextField(
                    value = minPayoutSats,
                    onValueChange = { minPayoutSats = it.filter { c -> c.isDigit() } },
                    label = { Text("Pool Min Payout (sats, optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rewardMethod,
                    onValueChange = { rewardMethod = it },
                    label = { Text("Reward Method (e.g., FPPS, PPLNS, Solo)") },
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
                onClick = {
                    val pwParam = if (initial != null && password.isEmpty()) null else password
                    error = onSave(
                        initial?.id ?: 0L,
                        name,
                        host,
                        port,
                        useTls,
                        worker,
                        pwParam,
                        payoutMethod,
                        minPayoutSats,
                        rewardMethod,
                        supportsLn,
                        notes
                    )
                },
                modifier = Modifier.testTag("save_pool_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
