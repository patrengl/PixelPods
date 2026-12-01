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
 * Voll-responsives Material-You-Homescreen-Widget für das Pixel 8 Pro (1x1 bis 4x3):
 * - 1×1 Schnellschalter: 1-Tap Zyklus-Umschalter + Akku
 * - 2×1 Kompakt-Pille: Akku + 1-Tap Modus-Button
 * - 2×2 Quadrat-Karte: L/R/Case-Akku + 2×2-Raster (ANC / Adaptiv / Transparenz / Aus)
 * - 4×1 Leisten-Pille: Akku + 3 direkte Modus-Buttons
 * - 4×2 Standard-Karte: Header + alle 4 Geräuschmodi
 * - 4×3 Pro-Karte: Zusätzlich Konversationserkennung, Call-Transparenz & Mikrofonwahl
 */
open class PodsGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            MINI_1X1,
            MINI_2X1,
            SQUARE_2X2,
            COMPACT_PILL_4X1,
            STANDARD_CARD_4X2,
            EXPANDED_PRO_CARD_4X3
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
        val w = size.width
        val h = size.height

        when {
            // 1x1 Mini-Kachel
            w < 108.dp && h < 108.dp -> Mini1x1Layout(state)

            // 2x1 oder schmales 1x2 Layout
            w < 220.dp && h < 108.dp -> Mini2x1Layout(context, state)

            // 2x2 Quadrat-Widget (oder 2x3)
            w < 220.dp && h >= 108.dp -> Square2x2Layout(context, state)

            // 4x1 schmale Leiste
            h < 108.dp -> CompactPillLayout(context, state)

            // 4x3 große Pro-Steuerkarte
            h >= 185.dp -> RegularCardContainer {
                ExpandedProCardLayout(context, state)
            }

            // 4x2 Standard-Karte
            else -> RegularCardContainer {
                StandardCardLayout(context, state)
            }
        }
    }

    @Composable
    private fun RegularCardContainer(content: @Composable () -> Unit) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(GlanceTheme.colors.widgetBackground)
                .padding(12.dp)
        ) {
            content()
        }
    }

    /**
     * 1×1 Pixel-Schnellschalter: 1-Tap wechselt sofort in den nächsten Modus!
     */
    @Composable
    private fun Mini1x1Layout(state: PodsUiState) {
        val isActive = state.noiseMode != NoiseControlMode.OFF
        val bg = if (isActive) GlanceTheme.colors.primaryContainer else GlanceTheme.colors.widgetBackground
        val fg = if (isActive) GlanceTheme.colors.onPrimaryContainer else GlanceTheme.colors.onSurface

        val batText = state.battery.lowestPodLevel?.let { "$it%" }
            ?: state.battery.case.levelPercent?.let { "C $it%" }
            ?: "Tippen"

        Box(
            contentAlignment = Alignment.Center,
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(bg)
                .clickable(actionRunCallback<CycleNoiseModeCallback>())
                .padding(6.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = state.noiseMode.shortLabelDe,
                    style = TextStyle(
                        color = fg,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    ),
                    maxLines = 1
                )
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    text = batText,
                    style = TextStyle(
                        color = fg,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp
                    ),
                    maxLines = 1
                )
            }
        }
    }

    /**
     * 2×1 Kompakt-Pille: Links Akkustände (öffnet App), Rechts direkter 1-Tap Modus-Umschalter.
     */
    @Composable
    private fun Mini2x1Layout(context: Context, state: PodsUiState) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(GlanceTheme.colors.widgetBackground)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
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
                        text = "AirPods",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        ),
                        maxLines = 1
                    )
                    val l = state.battery.left.levelPercent?.let { "L$it%" } ?: "L–"
                    val r = state.battery.right.levelPercent?.let { "R$it%" } ?: "R–"
                    Text(
                        text = "$l · $r",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 11.sp
                        ),
                        maxLines = 1
                    )
                }

                Spacer(GlanceModifier.width(6.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = GlanceModifier
                        .cornerRadius(16.dp)
                        .background(GlanceTheme.colors.primary)
                        .clickable(actionRunCallback<CycleNoiseModeCallback>())
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = state.noiseMode.shortLabelDe,
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }

    /**
     * 2×2 Quadrat-Widget im Pixel-Stil:
     * Oben kompakte L/R/Case-Akkuzeile, darunter 2×2-Raster mit allen 4 Modi!
     */
    @Composable
    private fun Square2x2Layout(context: Context, state: PodsUiState) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(GlanceTheme.colors.widgetBackground)
                .padding(10.dp)
        ) {
            Column(modifier = GlanceModifier.fillMaxSize()) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity(Intent(context, MainActivity::class.java)))
                ) {
                    val l = state.battery.left.levelPercent?.let { "L $it%" } ?: "L –"
                    val r = state.battery.right.levelPercent?.let { "R $it%" } ?: "R –"
                    val c = state.battery.case.levelPercent?.let { "C $it%" } ?: "C –"
                    Text(
                        text = "AirPods Pro 2",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = "$l · $r · $c",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 10.sp
                        ),
                        maxLines = 1
                    )
                }

                Spacer(GlanceModifier.height(6.dp))

                // 2x2 Modus-Raster: [ANC | Adaptiv] / [Transp. | Aus]
                Row(
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModeChip(
                        label = NoiseControlMode.ANC.shortLabelDe,
                        selected = state.noiseMode == NoiseControlMode.ANC,
                        mode = NoiseControlMode.ANC,
                        modifier = GlanceModifier.defaultWeight().padding(vertical = 8.dp)
                    )
                    Spacer(GlanceModifier.width(5.dp))
                    ModeChip(
                        label = NoiseControlMode.ADAPTIVE.shortLabelDe,
                        selected = state.noiseMode == NoiseControlMode.ADAPTIVE,
                        mode = NoiseControlMode.ADAPTIVE,
                        modifier = GlanceModifier.defaultWeight().padding(vertical = 8.dp)
                    )
                }

                Spacer(GlanceModifier.height(5.dp))

                Row(
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModeChip(
                        label = NoiseControlMode.TRANSPARENCY.shortLabelDe,
                        selected = state.noiseMode == NoiseControlMode.TRANSPARENCY,
                        mode = NoiseControlMode.TRANSPARENCY,
                        modifier = GlanceModifier.defaultWeight().padding(vertical = 8.dp)
                    )
                    Spacer(GlanceModifier.width(5.dp))
                    ModeChip(
                        label = NoiseControlMode.OFF.shortLabelDe,
                        selected = state.noiseMode == NoiseControlMode.OFF,
                        mode = NoiseControlMode.OFF,
                        modifier = GlanceModifier.defaultWeight().padding(vertical = 8.dp)
                    )
                }
            }
        }
    }

    @Composable
    private fun CompactPillLayout(context: Context, state: PodsUiState) {
        RegularCardContainer {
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
        private val MINI_1X1 = DpSize(56.dp, 56.dp)
        private val MINI_2X1 = DpSize(120.dp, 56.dp)
        private val SQUARE_2X2 = DpSize(120.dp, 120.dp)
        private val COMPACT_PILL_4X1 = DpSize(240.dp, 64.dp)
        private val STANDARD_CARD_4X2 = DpSize(260.dp, 130.dp)
        private val EXPANDED_PRO_CARD_4X3 = DpSize(260.dp, 200.dp)
    }
}

class PodsMini1x1GlanceWidget : PodsGlanceWidget()
class PodsSquare2x2GlanceWidget : PodsGlanceWidget()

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

class CycleNoiseModeCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        PodsForegroundService.startOrConnect(context)
        (context.applicationContext as PixelPodsApp).repository.cycleNoiseControlMode()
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
