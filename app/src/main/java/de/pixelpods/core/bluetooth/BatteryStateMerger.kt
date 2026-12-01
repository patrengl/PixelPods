package de.pixelpods.core.bluetooth

import de.pixelpods.core.model.ChargingStatus
import de.pixelpods.core.model.ComponentBattery
import de.pixelpods.core.model.PodsBatteryState
import kotlin.math.abs

/**
 * Verhindert Springen und Flackern der Akkuanzeige durch komponentenweises Zusammenführen:
 *
 * 1. Meldet ein einzelnes Paket für eine Komponente (z. B. das geschlossene oder leere Ladecase,
 *    oder ein schlafender Pod) `DISCONNECTED` / `null`, bleibt der zuletzt bekannte Prozentwert
 *    dieser Komponente erhalten ("Sticky Component Cache" wie unter iOS).
 * 2. Liegt bereits ein frischer 1%-genauer Wert vor (aus AAP oder AES-entschlüsseltem BLE),
 *    überschreibt ein unverschlüsseltes 10%-Fallback-Paket niemals z. B. 94% mit 90%.
 */
object BatteryStateMerger {

    private const val EXACT_VALUE_GRACE_MS = 180_000L // 3 Minuten Vorrang für 1%-Werte ggü. 10%-Schätzung

    fun merge(
        previous: PodsBatteryState,
        incoming: PodsBatteryState,
        previousExactTimestampMs: Long,
        nowMs: Long
    ): PodsBatteryState {
        val keepExactOverCoarse = previous.isExactOnePercent &&
            !incoming.isExactOnePercent &&
            (nowMs - previousExactTimestampMs) in 0..EXACT_VALUE_GRACE_MS

        val mergedLeft = mergeComponent(previous.left, incoming.left, keepExactOverCoarse)
        val mergedRight = mergeComponent(previous.right, incoming.right, keepExactOverCoarse)
        val mergedCase = mergeComponent(previous.case, incoming.case, keepExactOverCoarse)

        val resultingExact = incoming.isExactOnePercent ||
            (keepExactOverCoarse && previous.isExactOnePercent)

        return PodsBatteryState(
            left = mergedLeft,
            right = mergedRight,
            case = mergedCase,
            isExactOnePercent = resultingExact
        )
    }

    private fun mergeComponent(
        oldComp: ComponentBattery,
        newComp: ComponentBattery,
        keepExactOverCoarse: Boolean
    ): ComponentBattery {
        // Wenn das neue Paket keinen Wert für diese Teilkomponente liefert (z. B. Case schläft / leer),
        // behalte den letzten bekannten Prozentwert bei (ohne veraltetes Lade-Icon, falls getrennt).
        if (!newComp.isAvailable || newComp.levelPercent == null) {
            return if (oldComp.levelPercent != null) {
                oldComp.copy(
                    status = if (newComp.status == ChargingStatus.DISCONNECTED) {
                        ChargingStatus.DISCHARGING
                    } else {
                        oldComp.status
                    }
                )
            } else {
                newComp
            }
        }

        // Verhindere 10%-Rundungs-Springen (z. B. 86% -> 90% -> 86%), solange ein frischer 1%-Wert vorliegt
        if (keepExactOverCoarse && oldComp.levelPercent != null) {
            val diff = abs(oldComp.levelPercent - newComp.levelPercent)
            if (diff <= 10) {
                return oldComp.copy(status = newComp.status)
            }
        }

        return newComp
    }
}
