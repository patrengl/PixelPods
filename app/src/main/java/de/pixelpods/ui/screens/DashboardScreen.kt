package de.pixelpods.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsUiState

enum class WidgetPresetSize {
    MINI_1X1,
    SQUARE_2X2,
    WIDE_4X2
}

enum class QuickTileKind {
    MODE_CYCLE,
    CONTROL_DIALOG,
    CONVERSATION
}

enum class AppTab(val label: String, val topBarTitle: String) {
    OVERVIEW("Übersicht", "PixelPods"),
    MOTION("Bewegung", "Kopfbewegung"),
    ADVANCED("Erweitert", "Erweitert")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    state: PodsUiState,
    missingPermissions: List<String>,
    onRequestPermissions: () -> Unit,
    onReconnectClick: () -> Unit,
    onForceBleScan: () -> Unit,
    onPinWidgetPreset: (WidgetPresetSize) -> Unit,
    onAddQuickTile: (QuickTileKind) -> Unit,
    onOpenPixelClearCallingSettings: () -> Unit,
    onSelectNoiseMode: (NoiseControlMode) -> Unit,
    onAdaptiveStrengthChange: (Int) -> Unit,
    onToggleConversationAwareness: (Boolean) -> Unit,
    onToggleStemMode: (NoiseControlMode) -> Unit,
    onToggleInEarAutoPause: (Boolean) -> Unit,
    onToggleOneBudAnc: (Boolean) -> Unit,
    onToggleCaseSounds: (Boolean) -> Unit,
    onUpdateCallSettings: (CallEnhancerSettings) -> Unit,
    onSetHeadTrackingPreview: (Boolean) -> Unit,
    onRecalibrateHeadMotion: () -> Unit,
    onToggleAlternateHeadTrackingPacket: (Boolean) -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.OVERVIEW) }
    var motionUserPaused by rememberSaveable { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isForeground by remember {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isForeground = true
                Lifecycle.Event.ON_STOP -> isForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(selectedTab, state.aapStatus, motionUserPaused, isForeground) {
        val shouldStream = isForeground &&
            selectedTab == AppTab.MOTION &&
            !motionUserPaused &&
            state.aapStatus is AapConnectionStatus.Connected
        onSetHeadTrackingPreview(shouldStream)
        onDispose {
            onSetHeadTrackingPreview(false)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = selectedTab.topBarTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    IconButton(
                        onClick = {
                            onReconnectClick()
                            onForceBleScan()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Aktualisieren & neu verbinden"
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == AppTab.OVERVIEW,
                    onClick = { selectedTab = AppTab.OVERVIEW },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == AppTab.OVERVIEW) {
                                Icons.Filled.Headphones
                            } else {
                                Icons.Outlined.Headphones
                            },
                            contentDescription = null
                        )
                    },
                    label = { Text(AppTab.OVERVIEW.label) }
                )
                NavigationBarItem(
                    selected = selectedTab == AppTab.MOTION,
                    onClick = { selectedTab = AppTab.MOTION },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == AppTab.MOTION) {
                                Icons.Filled.Sensors
                            } else {
                                Icons.Outlined.Sensors
                            },
                            contentDescription = null
                        )
                    },
                    label = { Text(AppTab.MOTION.label) }
                )
                NavigationBarItem(
                    selected = selectedTab == AppTab.ADVANCED,
                    onClick = { selectedTab = AppTab.ADVANCED },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == AppTab.ADVANCED) {
                                Icons.Filled.Tune
                            } else {
                                Icons.Outlined.Tune
                            },
                            contentDescription = null
                        )
                    },
                    label = { Text(AppTab.ADVANCED.label) }
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            AppTab.OVERVIEW -> OverviewTab(
                state = state,
                missingPermissions = missingPermissions,
                onRequestPermissions = onRequestPermissions,
                onReconnectClick = onReconnectClick,
                onSelectNoiseMode = onSelectNoiseMode,
                onAdaptiveStrengthChange = onAdaptiveStrengthChange,
                onToggleConversationAwareness = onToggleConversationAwareness,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )

            AppTab.MOTION -> HeadMotionTab(
                state = state,
                isUserPaused = motionUserPaused,
                onTogglePause = { motionUserPaused = !motionUserPaused },
                onRecalibrate = onRecalibrateHeadMotion,
                onReconnectClick = onReconnectClick,
                onUpdateCallSettings = onUpdateCallSettings,
                onToggleAlternatePacket = onToggleAlternateHeadTrackingPacket,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )

            AppTab.ADVANCED -> AdvancedSettingsTab(
                state = state,
                onReconnectClick = onReconnectClick,
                onForceBleScan = onForceBleScan,
                onOpenHeadMotionTab = { selectedTab = AppTab.MOTION },
                onPinWidgetPreset = onPinWidgetPreset,
                onAddQuickTile = onAddQuickTile,
                onOpenPixelClearCallingSettings = onOpenPixelClearCallingSettings,
                onToggleStemMode = onToggleStemMode,
                onToggleInEarAutoPause = onToggleInEarAutoPause,
                onToggleOneBudAnc = onToggleOneBudAnc,
                onToggleCaseSounds = onToggleCaseSounds,
                onUpdateCallSettings = onUpdateCallSettings,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        }
    }
}

@Composable
internal fun SectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
