package de.pixelpods.ui.tile

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import de.pixelpods.PixelPodsApp
import de.pixelpods.R
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.service.PodsForegroundService

/**
 * Kachel 1: „AirPods Modus“ (1-Tap Zyklus-Umschalter direkt in den Schnelleinstellungen).
 * Zeigt den aktiven Modus sowie Links/Rechts-Akku im Untertitel.
 */
class NoiseControlTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileWithState()
    }

    override fun onClick() {
        super.onClick()
        val repo = (application as PixelPodsApp).repository
        PodsForegroundService.startOrConnect(this)
        repo.cycleNoiseControlMode()
        syncTileWithState()
    }

    private fun syncTileWithState() {
        val tile = qsTile ?: return
        val state = (application as PixelPodsApp).repository.state.value

        val iconRes = when (state.noiseMode) {
            NoiseControlMode.ANC -> R.drawable.ic_pods_anc
            NoiseControlMode.ADAPTIVE -> R.drawable.ic_pods_adaptive
            NoiseControlMode.TRANSPARENCY -> R.drawable.ic_pods_transparency
            NoiseControlMode.OFF -> R.drawable.ic_pods_off
        }

        val l = state.battery.left.levelPercent
        val r = state.battery.right.levelPercent
        val batterySuffix = when {
            l != null && r != null -> " · L$l% R$r%"
            state.battery.lowestPodLevel != null -> " · ${state.battery.lowestPodLevel}%"
            else -> ""
        }

        val connected = state.aapStatus is AapConnectionStatus.Connected

        tile.icon = Icon.createWithResource(this, iconRes)
        tile.label = getString(R.string.tile_label)
        tile.subtitle = if (connected || state.hasBleKeys) {
            "${state.noiseMode.shortLabelDe}$batterySuffix"
        } else {
            "Tippen zum Verbinden"
        }
        tile.state = if (connected && state.noiseMode != NoiseControlMode.OFF) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }
}
