package de.pixelpods.core.telephony

import kotlin.math.abs

enum class HeadGestureType {
    /** Kopfnicken (vertikal) -> Anruf annehmen */
    NOD_ACCEPT,
    /** Kopfschütteln (horizontal) -> Anruf ablehnen */
    SHAKE_REJECT
}

data class GestureDetectionEvent(
    val type: HeadGestureType,
    val confidence: Float,
    val timestampMs: Long
)

/**
 * Erkennt Kopfnicken (Pitch) und Kopfschütteln (Yaw) aus dem 50-Hz-AAP-IMU-Stream (Opcode 0x0017).
 *
 * Damit normales Umschauen niemals versehentlich einen Anruf ablehnt, verlangt der Detektor
 * innerhalb eines 900-ms-Zeitfensters mindestens einen vollständigen Richtungswechsel
 * (Hin-und-Zurück-Bewegung relativ zur gleitenden Ruhelage) sowie eine Abklingzeit (Cooldown).
 */
class HeadGestureDetector(
    private val pitchThreshold: Int = 1100,
    private val yawThreshold: Int = 1250,
    private val windowDurationMs: Long = 900L,
    private val cooldownMs: Long = 1800L
) {
    private data class TimedExcursion(val sign: Int, val peakDelta: Int, val timeMs: Long)

    private var baselinePitch: Float? = null
    private var baselineYaw: Float? = null
    private var lastFireTimestampMs: Long = -10_000L

    private val pitchPeaks = ArrayDeque<TimedExcursion>()
    private val yawPeaks = ArrayDeque<TimedExcursion>()

    fun reset() {
        baselinePitch = null
        baselineYaw = null
        pitchPeaks.clear()
        yawPeaks.clear()
    }

    fun onSample(
        pitchRaw: Short,
        yawRaw: Short,
        timestampMs: Long
    ): GestureDetectionEvent? {
        val p = pitchRaw.toFloat()
        val y = yawRaw.toFloat()

        // Gleitende Ruhelage initialisieren oder langsam nachführen
        val baseP = baselinePitch?.let { it * 0.94f + p * 0.06f } ?: p
        val baseY = baselineYaw?.let { it * 0.94f + y * 0.06f } ?: y
        baselinePitch = baseP
        baselineYaw = baseY

        if (timestampMs - lastFireTimestampMs < cooldownMs) {
            return null
        }

        val deltaPitch = (p - baseP).toInt()
        val deltaYaw = (y - baseY).toInt()

        pruneOld(pitchPeaks, timestampMs)
        pruneOld(yawPeaks, timestampMs)

        recordExcursion(pitchPeaks, deltaPitch, pitchThreshold, timestampMs)
        recordExcursion(yawPeaks, deltaYaw, yawThreshold, timestampMs)

        // Prüfe auf Richtungswechsel (+ -> - oder - -> +) mit klarer Dominanz einer Achse
        val nodConfidence = evaluateReversalConfidence(pitchPeaks, pitchThreshold)
        val shakeConfidence = evaluateReversalConfidence(yawPeaks, yawThreshold)

        if (nodConfidence >= 1.0f && nodConfidence > shakeConfidence * 1.15f) {
            lastFireTimestampMs = timestampMs
            pitchPeaks.clear()
            yawPeaks.clear()
            return GestureDetectionEvent(
                type = HeadGestureType.NOD_ACCEPT,
                confidence = nodConfidence.coerceAtMost(2.0f) / 2.0f,
                timestampMs = timestampMs
            )
        }

        if (shakeConfidence >= 1.0f && shakeConfidence > nodConfidence * 1.15f) {
            lastFireTimestampMs = timestampMs
            pitchPeaks.clear()
            yawPeaks.clear()
            return GestureDetectionEvent(
                type = HeadGestureType.SHAKE_REJECT,
                confidence = shakeConfidence.coerceAtMost(2.0f) / 2.0f,
                timestampMs = timestampMs
            )
        }

        return null
    }

    private fun pruneOld(deque: ArrayDeque<TimedExcursion>, nowMs: Long) {
        while (deque.isNotEmpty() && nowMs - deque.first().timeMs > windowDurationMs) {
            deque.removeFirst()
        }
    }

    private fun recordExcursion(
        deque: ArrayDeque<TimedExcursion>,
        delta: Int,
        threshold: Int,
        nowMs: Long
    ) {
        val absDelta = abs(delta)
        if (absDelta < threshold) return
        val sign = if (delta > 0) 1 else -1
        val last = deque.lastOrNull()
        if (last != null && last.sign == sign) {
            if (absDelta > last.peakDelta) {
                deque.removeLast()
                deque.addLast(TimedExcursion(sign, absDelta, nowMs))
            }
        } else {
            deque.addLast(TimedExcursion(sign, absDelta, nowMs))
        }
    }

    private fun evaluateReversalConfidence(
        deque: ArrayDeque<TimedExcursion>,
        threshold: Int
    ): Float {
        if (deque.size < 2) return 0f
        var hasPositive = false
        var hasNegative = false
        var maxPeak = 0
        for (item in deque) {
            if (item.sign > 0) hasPositive = true
            if (item.sign < 0) hasNegative = true
            if (item.peakDelta > maxPeak) maxPeak = item.peakDelta
        }
        return if (hasPositive && hasNegative) {
            maxPeak.toFloat() / threshold.toFloat()
        } else {
            0f
        }
    }
}
