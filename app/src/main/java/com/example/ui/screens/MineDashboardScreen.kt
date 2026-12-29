package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeviceThermostat
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.Formatters
import com.example.ui.SatoshiMinerUiState
import com.example.ui.components.HashrateSparklineChart
import com.example.ui.components.MetricCell
import com.example.ui.components.MinerCard
import com.example.ui.components.MiningStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.theme.BitcoinAmber
import com.example.ui.theme.BitcoinAmberBright
import com.example.ui.theme.BitcoinAmberDim
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MineDashboardScreen(
    state: SatoshiMinerUiState,
    onStartMining: () -> Unit,
    onStopMining: () -> Unit,
    onSelectCpuLimit: (Int) -> Unit,
    onChangeThreads: (Int) -> Unit,
    onOpenPoolTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cpuOptions = listOf(10, 25, 50, 75, 100)
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_miner_hero)
    } else {
        null
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Mining Control Card with dark ASIC photography
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = CharcoalElevated,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        AsyncImage(
                            model = R.drawable.img_miner_hero,
                            contentDescription = stringResource(R.string.hero_banner_cd),
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            alpha = 0.55f,
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(20.dp))
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            ObsidianBlack.copy(alpha = 0.94f),
                                            ObsidianBlack.copy(alpha = 0.72f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )

                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Filled.Bolt,
                                        contentDescription = null,
                                        tint = BitcoinAmber,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "SatoshiMiner",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                MiningStatusBadge(status = state.miningStatus)
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = "CURRENT HASHRATE",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = Formatters.formatHashrate(state.currentHashrateHs),
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = if (state.currentHashrateHs > 0.0) BitcoinAmberBright else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (state.activePool != null) {
                                    "${state.activePool.name} • ${state.activePool.host}:${state.activePool.port}"
                                } else {
                                    "No pool configured — add a Stratum V1 pool to start"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (state.isMiningRequested) {
                                    Button(
                                        onClick = onStopMining,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = StatusCrimson,
                                            contentColor = ObsidianBlack
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("stop_mining_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Stop,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.action_stop_mining))
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            if (state.activePool == null) onOpenPoolTab() else onStartMining()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BitcoinAmber,
                                            contentColor = ObsidianBlack
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("start_mining_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            if (state.activePool == null) "Configure Pool" else stringResource(R.string.action_start_mining)
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = onOpenPoolTab,
                                    border = BorderStroke(1.dp, HairlineBorder),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("open_pool_button")
                                ) {
                                    Text(
                                        text = "Pool",
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Mining Overview & Sparkline Card
            item {
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_mining_overview),
                        icon = Icons.Outlined.Speed,
                        trailing = {
                            Text(
                                text = "Diff ${String.format("%.4g", state.currentDifficulty)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = BitcoinAmber
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    HashrateSparklineChart(samples = state.hashrateSamples)

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricCell(
                            label = "Average",
                            value = Formatters.formatHashrate(state.averageHashrateHs),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Peak",
                            value = Formatters.formatHashrate(state.peakHashrateHs),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Hashes",
                            value = Formatters.formatCount(state.totalHashesSession),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = HairlineBorder
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricCell(
                            label = "Accepted",
                            value = state.acceptedShares.toString(),
                            accentColor = StatusEmerald,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Rejected",
                            value = state.rejectedShares.toString(),
                            accentColor = if (state.rejectedShares > 0) StatusCrimson else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Stale",
                            value = state.staleShares.toString(),
                            accentColor = if (state.staleShares > 0) StatusAmber else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (state.activeJobId != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Active Stratum job: ${state.activeJobId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // CPU Resource Management
            item {
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_cpu_management),
                        icon = Icons.Outlined.Memory,
                        trailing = {
                            Text(
                                text = "${state.settings.cpuLimitPercent}% cap",
                                style = MaterialTheme.typography.labelMedium,
                                color = BitcoinAmber
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        cpuOptions.forEach { pct ->
                            val selected = state.settings.cpuLimitPercent == pct
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectCpuLimit(pct) },
                                label = {
                                    Text(
                                        text = "$pct%",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = BitcoinAmberDim,
                                    selectedLabelColor = BitcoinAmberBright
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = HairlineBorder,
                                    selectedBorderColor = BitcoinAmber
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("cpu_limit_${pct}_chip")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Mining Threads",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${state.hardware.availableCores} CPU cores available",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onChangeThreads(state.settings.threadCount - 1) },
                                enabled = state.settings.threadCount > 1,
                                modifier = Modifier.testTag("threads_decrease_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = "Decrease mining threads",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Text(
                                text = state.settings.threadCount.toString(),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = BitcoinAmberBright,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            IconButton(
                                onClick = { onChangeThreads(state.settings.threadCount + 1) },
                                enabled = state.settings.threadCount < state.hardware.availableCores,
                                modifier = Modifier.testTag("threads_increase_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Increase mining threads",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Hardware Monitoring
            item {
                val hw = state.hardware
                val tempColor = when {
                    hw.temperatureCelsius == null -> MaterialTheme.colorScheme.onSurface
                    hw.temperatureCelsius >= state.settings.thermalLimitCelsius -> StatusCrimson
                    hw.temperatureCelsius >= state.settings.thermalLimitCelsius - 4 -> StatusAmber
                    else -> StatusEmerald
                }
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_hardware_monitoring),
                        icon = Icons.Outlined.DeviceThermostat,
                        trailing = {
                            Text(
                                text = hw.thermalStatusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = tempColor
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCell(
                            label = hw.cpuLabel,
                            value = String.format("%.1f%%", hw.cpuUsagePercent),
                            subtitle = "${state.settings.threadCount} threads active",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Device RAM",
                            value = "${hw.ramUsedMb} MB",
                            subtitle = "of ${hw.ramTotalMb} MB",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Battery Temp",
                            value = hw.temperatureCelsius?.let { String.format("%.1f°C", it) } ?: "N/A",
                            accentColor = tempColor,
                            subtitle = "Limit ${state.settings.thermalLimitCelsius}°C",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Network Monitoring
            item {
                val hw = state.hardware
                MinerCard {
                    SectionHeader(
                        title = stringResource(R.string.section_network_monitoring),
                        icon = Icons.Outlined.Lan,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (hw.isInternetConnected) Icons.Outlined.Wifi else Icons.Outlined.WifiOff,
                                    contentDescription = null,
                                    tint = if (hw.isInternetConnected) StatusEmerald else StatusCrimson,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = hw.networkTransportLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (hw.isInternetConnected) StatusEmerald else StatusCrimson
                                )
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricCell(
                            label = "Latency",
                            value = state.latencyMs?.let { "${it} ms" } ?: "—",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Last Share",
                            value = Formatters.formatTime(state.lastAcceptedShareMs),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCell(
                            label = "Reconnects",
                            value = state.reconnectCount.toString(),
                            accentColor = if (state.reconnectCount > 0) StatusAmber else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Transparency Guarantee Banner
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = BitcoinAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.notice_no_fake_data),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}
