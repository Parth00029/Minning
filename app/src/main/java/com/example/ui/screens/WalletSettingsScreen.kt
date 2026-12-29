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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.Formatters
import com.example.ui.SatoshiMinerUiState
import com.example.ui.components.MinerCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.BitcoinAmber
import com.example.ui.theme.BitcoinAmberBright
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusCrimsonContainer
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.wallet.BitcoinAddressValidator
import kotlin.math.roundToInt

@Composable
fun WalletSettingsScreen(
    state: SatoshiMinerUiState,
    onSaveWallet: (String, String, String) -> String?,
    onUpdateSafety: (Int, Boolean, Boolean, Boolean, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var onChainInput by remember { mutableStateOf(state.settings.onChainAddress) }
    var lightningInput by remember { mutableStateOf(state.settings.lightningDestination) }
    var workerIdInput by remember { mutableStateOf(state.settings.workerIdentifier) }
    var walletError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.settings.onChainAddress, state.settings.lightningDestination, state.settings.workerIdentifier) {
        if (onChainInput.isEmpty() && state.settings.onChainAddress.isNotEmpty()) {
            onChainInput = state.settings.onChainAddress
        }
        if (lightningInput.isEmpty() && state.settings.lightningDestination.isNotEmpty()) {
            lightningInput = state.settings.lightningDestination
        }
        if (workerIdInput.isEmpty() && state.settings.workerIdentifier.isNotEmpty()) {
            workerIdInput = state.settings.workerIdentifier
        }
    }

    val liveOnChainCheck = remember(onChainInput) {
        if (onChainInput.isBlank()) null else BitcoinAddressValidator.validateOnChain(onChainInput)
    }
    val liveLnCheck = remember(lightningInput) {
        if (lightningInput.isBlank()) null else BitcoinAddressValidator.validateLightning(lightningInput)
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Security Warning Card
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StatusCrimsonContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, StatusCrimson.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Security,
                            contentDescription = null,
                            tint = StatusCrimson,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.wallet_security_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Wallet Configuration Form
            item {
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_wallet_config),
                        icon = Icons.Outlined.AccountBalanceWallet
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.wallet_not_connected_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = onChainInput,
                        onValueChange = {
                            onChainInput = it
                            walletError = null
                        },
                        label = { Text("Bitcoin On-chain Address (bc1q / bc1p / 1 / 3)") },
                        singleLine = true,
                        isError = liveOnChainCheck != null && !liveOnChainCheck.isValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wallet_onchain_input")
                    )
                    if (liveOnChainCheck != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        ValidationStatusRow(
                            isValid = liveOnChainCheck.isValid,
                            text = "${liveOnChainCheck.kind.displayName}: ${liveOnChainCheck.message}"
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = lightningInput,
                        onValueChange = {
                            lightningInput = it
                            walletError = null
                        },
                        label = { Text("Lightning Address or BOLT11 Invoice") },
                        singleLine = true,
                        isError = liveLnCheck != null && !liveLnCheck.isValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wallet_lightning_input")
                    )
                    if (liveLnCheck != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        ValidationStatusRow(
                            isValid = liveLnCheck.isValid,
                            text = "${liveLnCheck.kind.displayName}: ${liveLnCheck.message}"
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = workerIdInput,
                        onValueChange = { workerIdInput = it },
                        label = { Text("Mining Pool Worker Identifier") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wallet_worker_input")
                    )

                    if (walletError != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(walletError!!, style = MaterialTheme.typography.bodySmall, color = StatusCrimson)
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = {
                            walletError = onSaveWallet(onChainInput, lightningInput, workerIdInput)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BitcoinAmber,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("save_wallet_button")
                    ) {
                        Text("Validate & Save Destinations")
                    }
                }
            }

            // Safety & Thermal Protection
            item {
                val s = state.settings
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_safety_controls),
                        icon = Icons.Outlined.Shield
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Thermal Pause Limit",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${s.thermalLimitCelsius}°C",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            color = BitcoinAmberBright
                        )
                    }
                    Slider(
                        value = s.thermalLimitCelsius.toFloat(),
                        onValueChange = { value ->
                            onUpdateSafety(
                                value.roundToInt(),
                                s.idleOnlyMode,
                                s.chargingOnlyMode,
                                s.autoResumeOnReconnect,
                                s.backgroundServiceEnabled
                            )
                        },
                        valueRange = 36f..55f,
                        steps = 18,
                        colors = SliderDefaults.colors(
                            thumbColor = BitcoinAmber,
                            activeTrackColor = BitcoinAmber
                        ),
                        modifier = Modifier.testTag("thermal_limit_slider")
                    )

                    SafetySwitchRow(
                        title = "Idle-Only Mining Mode",
                        subtitle = "Automatically pause hashing whenever screen is on",
                        checked = s.idleOnlyMode,
                        onCheckedChange = {
                            onUpdateSafety(s.thermalLimitCelsius, it, s.chargingOnlyMode, s.autoResumeOnReconnect, s.backgroundServiceEnabled)
                        }
                    )
                    SafetySwitchRow(
                        title = "Charging-Only Mode",
                        subtitle = "Pause hashing when running on battery",
                        checked = s.chargingOnlyMode,
                        onCheckedChange = {
                            onUpdateSafety(s.thermalLimitCelsius, s.idleOnlyMode, it, s.autoResumeOnReconnect, s.backgroundServiceEnabled)
                        }
                    )
                    SafetySwitchRow(
                        title = "Auto-Resume on Reconnect",
                        subtitle = "Resume active hashing after Stratum connection recovers",
                        checked = s.autoResumeOnReconnect,
                        onCheckedChange = {
                            onUpdateSafety(s.thermalLimitCelsius, s.idleOnlyMode, s.chargingOnlyMode, it, s.backgroundServiceEnabled)
                        }
                    )
                    SafetySwitchRow(
                        title = "Background Session Service",
                        subtitle = "Show persistent notification with Stop control when mining",
                        checked = s.backgroundServiceEnabled,
                        onCheckedChange = {
                            onUpdateSafety(s.thermalLimitCelsius, s.idleOnlyMode, s.chargingOnlyMode, s.autoResumeOnReconnect, it)
                        }
                    )
                }
            }

            // Mining Session History
            item {
                SectionHeader(
                    title = stringResource(R.string.section_session_history),
                    icon = Icons.Outlined.History
                )
            }
            if (state.sessions.isEmpty()) {
                item {
                    MinerCard {
                        Text(
                            text = "No mining sessions recorded yet. Every session you start persists here in local SQLite storage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(state.sessions, key = { "session_${it.id}" }) { session ->
                    MinerCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = session.poolName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${Formatters.formatDateTime(session.startedAtMs)} • ${Formatters.formatDuration(session.startedAtMs, session.endedAtMs)} • ${session.exitReason}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Text(
                                    text = "Avg ${Formatters.formatHashrate(session.avgHashrateHs)} • ${Formatters.formatCount(session.totalHashes)} hashes • A:${session.acceptedShares} R:${session.rejectedShares} S:${session.staleShares}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ValidationStatusRow(isValid: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (isValid) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = if (isValid) StatusEmerald else StatusCrimson,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isValid) StatusEmerald else StatusCrimson
        )
    }
}

@Composable
private fun SafetySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
