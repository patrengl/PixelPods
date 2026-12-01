package de.pixelpods.ui.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import de.pixelpods.MainActivity
import de.pixelpods.PixelPodsApp
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsUiState
import de.pixelpods.core.service.PodsForegroundService

private val KEY_NOISE_MODE = ActionParameters.Key<Int>("noise_mode_byte")

/**
 * Responsives Material-You-Homescreen-Widget für das Pixel 8 Pro:
 * - Kompakt-Pille (4x1): Akku + schnelle 1-Tap-Umschalter (ANC / Adaptiv / Transparenz)
 * - Standard-Karte (4x2): L / R / Case Akku + alle 4 Geräuschkontroll-Modi
 * - Pro-Steuerkarte (4x3): Zusätzlich Konversationserkennung, Call-Transparenz & Mikrofon-Wahl
 */
class PodsGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            COMPACT_PILL,
            STANDARD_CARD,
            EXPANDED_PRO_CARD
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = (context.applicationContext as PixelPodsApp).repository
        provideContent {
            val state by repo.state.collectAsState()
            GlanceTheme {
                WidgetRoot(context = context, state = state)
            }
        }
    }

    @Composable
    private fun WidgetRoot(context: Context, state: PodsUiState) {
        val size = LocalSize.current
        val isExpanded = size.height >= 185.dp
        val isCompactPill = size.height < 105.dp

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(GlanceTheme.colors.widgetBackground)
                .padding(12.dp)
        ) {
            when {
                isCompactPill -> CompactPillLayout(context, state)
                isExpanded -> ExpandedProCardLayout(context, state)
                else -> StandardCardLayout(context, state)
            }
        }
    }

    @Composable
    private fun CompactPillLayout(context: Context, state: PodsUiState) {
        Row(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity(Intent(context, MainActivity::class.java)))
            ) {
                Text(
                    text = state.metadata.name,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    ),
                    maxLines = 1
                )
                Text(
                    text = formatBatterySummary(state),
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp
                    ),
                    maxLines = 1
                )
            }

            val quickModes = listOf(
                NoiseControlMode.ANC,
                NoiseControlMode.ADAPTIVE,
                NoiseControlMode.TRANSPARENCY
            )
            quickModes.forEach { mode ->
                Spacer(GlanceModifier.width(4.dp))
                ModeChip(
                    label = mode.shortLabelDe,
                    selected = state.noiseMode == mode,
                    mode = mode,
                    modifier = GlanceModifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
    }

    @Composable
    private fun StandardCardLayout(context: Context, state: PodsUiState) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            HeaderRow(context, state)
            Spacer(GlanceModifier.height(8.dp))
            ModeButtonsRow(state)
        }
    }

    @Composable
    private fun ExpandedProCardLayout(context: Context, state: PodsUiState) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            HeaderRow(context, state)
            Spacer(GlanceModifier.height(10.dp))
            ModeButtonsRow(state)
            Spacer(GlanceModifier.height(10.dp))

            // Zusatzreihe für Gesprächserkennung & Telefonie-Schnellsteuerung
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickTogglePill(
                    title = if (state.conversationAwarenessEnabled) "Gespräch: Ein" else "Gespräch: Aus",
                    active = state.conversationAwarenessEnabled,
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(actionRunCallback<ToggleConversationAwarenessCallback>())
                )
                Spacer(GlanceModifier.width(6.dp))
                QuickTogglePill(
                    title = if (state.callSettings.autoTransparencyOnCall) "Call-Transp.: Ein" else "Call-Transp.: Aus",
                    active = state.callSettings.autoTransparencyOnCall,
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(actionRunCallback<ToggleCallAutoTransparencyCallback>())
                )
                Spacer(GlanceModifier.width(6.dp))
                QuickTogglePill(
                    title = when (state.callSettings.preferredMicMode) {
                        MicrophoneMode.AUTO -> "Mic: Auto"
                        MicrophoneMode.ALWAYS_LEFT -> "Mic: Links"
                        MicrophoneMode.ALWAYS_RIGHT -> "Mic: Rechts"
                    },
                    active = state.callSettings.preferredMicMode != MicrophoneMode.AUTO,
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(actionRunCallback<CycleMicModeCallback>())
                )
            }
        }
    }

    @Composable
    private fun HeaderRow(context: Context, state: PodsUiState) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                val statusTag = when (state.aapStatus) {
                    is AapConnectionStatus.Connected ->
                        if (state.isCallActive) "Im Telefonat" else "AAP Verbunden"
                    is AapConnectionStatus.BleFallbackOnly -> "BLE-Modus"
                    is AapConnectionStatus.Connecting -> "Verbinde…"
                    else -> when {
                        state.lidState.labelDe.isNotBlank() -> state.lidState.labelDe
                        state.hasBleKeys -> "Im Case (BLE 1%)"
                        else -> "Getrennt"
                    }
                }
                Text(
                    text = "${state.metadata.name}  ·  $statusTag",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    ),
                    maxLines = 1
                )
                Text(
                    text = formatBatterySummary(state),
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 12.sp
                    ),
                    maxLines = 1
                )
            }

            Box(
                modifier = GlanceModifier
                    .cornerRadius(14.dp)
                    .background(GlanceTheme.colors.secondaryContainer)
                    .clickable(actionRunCallback<ReconnectPodsCallback>())
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "Sync",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSecondaryContainer,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp
                    )
                )
            }
        }
    }

    @Composable
    private fun ModeButtonsRow(state: PodsUiState) {
        val modes = listOf(
            NoiseControlMode.ANC,
            NoiseControlMode.ADAPTIVE,
            NoiseControlMode.TRANSPARENCY,
            NoiseControlMode.OFF
        )
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            modes.forEachIndexed { index, mode ->
                if (index > 0) Spacer(GlanceModifier.width(6.dp))
                ModeChip(
                    label = mode.shortLabelDe,
                    selected = state.noiseMode == mode,
                    mode = mode,
                    modifier = GlanceModifier
                        .defaultWeight()
                        .padding(vertical = 10.dp)
                )
            }
        }
    }

    @Composable
    private fun ModeChip(
        label: String,
        selected: Boolean,
        mode: NoiseControlMode,
        modifier: GlanceModifier = GlanceModifier
    ) {
        val bg = if (selected) GlanceTheme.colors.primary else GlanceTheme.colors.surfaceVariant
        val fg = if (selected) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSurfaceVariant

        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .cornerRadius(16.dp)
                .background(bg)
                .clickable(
                    actionRunCallback<SetNoiseModeCallback>(
                        actionParametersOf(KEY_NOISE_MODE to mode.aapValue.toInt())
                    )
                )
        ) {
            Text(
                text = label,
                style = TextStyle(
                    color = fg,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 12.sp
                ),
                maxLines = 1
            )
        }
    }

    @Composable
    private fun QuickTogglePill(
        title: String,
        active: Boolean,
        modifier: GlanceModifier = GlanceModifier
    ) {
        val bg = if (active) GlanceTheme.colors.tertiaryContainer else GlanceTheme.colors.surfaceVariant
        val fg = if (active) GlanceTheme.colors.onTertiaryContainer else GlanceTheme.colors.onSurfaceVariant
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .cornerRadius(14.dp)
                .background(bg)
                .padding(vertical = 8.dp, horizontal = 6.dp)
        ) {
            Text(
                text = title,
                style = TextStyle(
                    color = fg,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp
                ),
                maxLines = 1
            )
        }
    }

    private fun formatBatterySummary(state: PodsUiState): String {
        val l = state.battery.left.levelPercent?.let {
            "L $it%${if (state.battery.left.status.isCharging) "⚡" else ""}"
        } ?: "L –"
        val r = state.battery.right.levelPercent?.let {
            "R $it%${if (state.battery.right.status.isCharging) "⚡" else ""}"
        } ?: "R –"
        val c = state.battery.case.levelPercent?.let {
            "Case $it%${if (state.battery.case.status.isCharging) "⚡" else ""}"
        } ?: "Case –"
        return "$l  ·  $r  ·  $c"
    }

    companion object {
        private val COMPACT_PILL = DpSize(240.dp, 64.dp)
        private val STANDARD_CARD = DpSize(260.dp, 130.dp)
        private val EXPANDED_PRO_CARD = DpSize(260.dp, 200.dp)
    }
}

class SetNoiseModeCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val rawByte = parameters[KEY_NOISE_MODE]?.toByte() ?: return
        val mode = NoiseControlMode.fromAapByte(rawByte) ?: return
        PodsForegroundService.startOrConnect(context)
        (context.applicationContext as PixelPodsApp).repository.setNoiseControlMode(mode)
    }
}

class ToggleConversationAwarenessCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        PodsForegroundService.startOrConnect(context)
        val repo = (context.applicationContext as PixelPodsApp).repository
        repo.setConversationAwareness(!repo.state.value.conversationAwarenessEnabled)
    }
}

class ToggleCallAutoTransparencyCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val repo = (context.applicationContext as PixelPodsApp).repository
        val current = repo.state.value.callSettings
        repo.updateCallEnhancerSettings(
            current.copy(autoTransparencyOnCall = !current.autoTransparencyOnCall)
        )
    }
}

class CycleMicModeCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        PodsForegroundService.startOrConnect(context)
        val repo = (context.applicationContext as PixelPodsApp).repository
        val next = when (repo.state.value.callSettings.preferredMicMode) {
            MicrophoneMode.AUTO -> MicrophoneMode.ALWAYS_LEFT
            MicrophoneMode.ALWAYS_LEFT -> MicrophoneMode.ALWAYS_RIGHT
            MicrophoneMode.ALWAYS_RIGHT -> MicrophoneMode.AUTO
        }
        repo.setPreferredMicrophone(next)
    }
}

class ReconnectPodsCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        PodsForegroundService.startOrConnect(context)
        (context.applicationContext as PixelPodsApp).repository.connectToPairedAirPods()
    }
}
