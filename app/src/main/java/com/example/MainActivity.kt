package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.SatoshiMinerViewModel
import com.example.ui.screens.EarningsScreen
import com.example.ui.screens.MineDashboardScreen
import com.example.ui.screens.PoolScreen
import com.example.ui.screens.WalletSettingsScreen
import com.example.ui.theme.BitcoinAmber
import com.example.ui.theme.BitcoinAmberBright
import com.example.ui.theme.BitcoinAmberDim
import com.example.ui.theme.CharcoalDeep
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SatoshiMinerTheme
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusCrimsonContainer
import com.example.ui.theme.StatusEmerald
import com.example.ui.theme.StatusEmeraldContainer
import com.example.ui.theme.TextSecondary

enum class MinerTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    MINE(R.string.nav_mine, Icons.Filled.Speed, Icons.Outlined.Speed, "nav_mine"),
    EARNINGS(R.string.nav_earnings, Icons.Filled.Payments, Icons.Outlined.Payments, "nav_earnings"),
    POOL(R.string.nav_pool, Icons.Filled.Lan, Icons.Outlined.Lan, "nav_pool"),
    WALLET(R.string.nav_wallet, Icons.Filled.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet, "nav_wallet")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SatoshiMinerTheme {
                SatoshiMinerApp()
            }
        }
    }
}

@Composable
fun SatoshiMinerApp(viewModel: SatoshiMinerViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(MinerTab.MINE) }
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Proceed with user-authorized mining regardless of notification grant.
        viewModel.startMining()
    }

    val requestStartMining: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            state.settings.backgroundServiceEnabled &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startMining()
        }
    }

    BackHandler(enabled = currentTab != MinerTab.MINE) {
        currentTab = MinerTab.MINE
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = ObsidianBlack,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = CharcoalDeep,
                        tonalElevation = 0.dp
                    ) {
                        MinerTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = BitcoinAmberBright,
                                    selectedTextColor = BitcoinAmberBright,
                                    indicatorColor = BitcoinAmberDim,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = CharcoalDeep,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets(0))
                    ) {
                        Spacer(modifier = Modifier.weight(1f))
                        MinerTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = BitcoinAmberBright,
                                    selectedTextColor = BitcoinAmberBright,
                                    indicatorColor = BitcoinAmberDim,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    val bannerText = state.lastError ?: state.userMessage
                    val isError = state.lastError != null
                    AnimatedVisibility(
                        visible = bannerText != null,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = if (isError) StatusCrimsonContainer else StatusEmeraldContainer,
                            border = BorderStroke(
                                1.dp,
                                (if (isError) StatusCrimson else StatusEmerald).copy(alpha = 0.5f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = bannerText ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isError) StatusCrimson else StatusEmerald,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                IconButton(
                                    onClick = viewModel::dismissBanner,
                                    modifier = Modifier.testTag("dismiss_banner_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Dismiss message",
                                        tint = if (isError) StatusCrimson else StatusEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (currentTab) {
                            MinerTab.MINE -> MineDashboardScreen(
                                state = state,
                                onStartMining = requestStartMining,
                                onStopMining = { viewModel.stopMining() },
                                onSelectCpuLimit = viewModel::updateCpuLimit,
                                onChangeThreads = viewModel::updateThreadCount,
                                onOpenPoolTab = { currentTab = MinerTab.POOL }
                            )

                            MinerTab.EARNINGS -> EarningsScreen(
                                state = state,
                                onRecordEarning = viewModel::recordPoolEarning,
                                onRecordPayout = viewModel::recordPayout,
                                onVerifyPayoutTx = viewModel::verifyPayoutTx,
                                onDeleteEarning = viewModel::deleteEarning,
                                onDeletePayout = viewModel::deletePayout
                            )

                            MinerTab.POOL -> PoolScreen(
                                state = state,
                                onSelectPool = viewModel::selectActivePool,
                                onConnectPool = viewModel::connectPoolOnly,
                                onDisconnectPool = viewModel::disconnectPool,
                                onSavePool = viewModel::savePool,
                                onDeletePool = viewModel::deletePool,
                                onRunSelfTest = viewModel::runSelfTest,
                                onClearLogs = viewModel::clearLogs
                            )

                            MinerTab.WALLET -> WalletSettingsScreen(
                                state = state,
                                onSaveWallet = viewModel::saveWalletConfig,
                                onUpdateSafety = viewModel::updateSafetySettings
                            )
                        }
                    }
                }
            }
        }
    }
}
