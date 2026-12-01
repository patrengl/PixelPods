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
 * Pixel Quick-Settings-Kachel für den 1-Tap-Wechsel zwischen ANC, Adaptiv, Transparenz und Aus
 * direkt aus der heruntergezogenen Statusleiste (analog zum iOS Control Center).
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

        val batterySuffix = state.battery.lowestPodLevel?.let { " · $it%" }.orEmpty()
        val connected = state.aapStatus is AapConnectionStatus.Connected

        tile.icon = Icon.createWithResource(this, iconRes)
        tile.label = getString(R.string.tile_label)
        tile.subtitle = if (connected) {
            "${state.noiseMode.shortLabelDe}$batterySuffix"
        } else {
            "Verbinden"
        }
        tile.state = if (connected && state.noiseMode != NoiseControlMode.OFF) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }
}
