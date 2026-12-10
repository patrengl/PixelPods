package de.pixelpods.core.telephony

import kotlin.math.roundToInt

data class HeadMotionFrame(
    val isCalibrated: Boolean,
    val pitchDeg: Float,
    val yawDeg: Float,
    val rollDeg: Float,
    val horizontalAccel: Float,
    val verticalAccel: Float,
    val pitchDeltaRaw: Short,
    val yawDeltaRaw: Short,
    val sampleCount: Long,
    val accelHistory: List<Pair<Float, Float>>
)

/**
 * Verarbeitet rohe 50-Hz-IMU-Samples (AAP Opcode 0x0017) zu kalibrierten Kopf- & AirPod-Winkeln
 * (Pitch/Yaw/Roll in Grad) sowie einer geglätteten Verlaufshistorie für die Live-Grafik.
 *
 * Reine Kotlin-Klasse ohne Android-Abhängigkeiten (vollständig per JUnit testbar).
 */
class HeadMotionTracker(
    private val calibrationSampleTarget: Int = DEFAULT_CALIBRATION_SAMPLES,
    private val maxHistorySize: Int = DEFAULT_MAX_HISTORY
) {
    private val calibrationSamples = mutableListOf<Triple<Int, Int, Int>>()
    private val accelDeque = ArrayDeque<Pair<Float, Float>>()

    private var calibrated = false
    private var o1Neutral = 19000
    private var o2Neutral = 0
    private var o3Neutral = 0
    private var totalSamples = 0L

    fun onSample(
        o1: Short,
        o2: Short,
        o3: Short,
        horizontalAccel: Short,
        verticalAccel: Short
    ): HeadMotionFrame {
        totalSamples++

        val hAccel = horizontalAccel.toFloat()
        val vAccel = verticalAccel.toFloat()

        accelDeque.addLast(hAccel to vAccel)
        while (accelDeque.size > maxHistorySize) {
            accelDeque.removeFirst()
        }

        val o1Int = o1.toInt()
        val o2Int = o2.toInt()
        val o3Int = o3.toInt()

        if (!calibrated) {
            calibrationSamples.add(Triple(o1Int, o2Int, o3Int))
            if (calibrationSamples.size >= calibrationSampleTarget) {
                calibrateFromSamples()
            }
        }

        if (!calibrated) {
            return HeadMotionFrame(
                isCalibrated = false,
                pitchDeg = 0f,
                yawDeg = 0f,
                rollDeg = 0f,
                horizontalAccel = hAccel,
                verticalAccel = vAccel,
                pitchDeltaRaw = 0,
                yawDeltaRaw = 0,
                sampleCount = totalSamples,
                accelHistory = accelDeque.toList()
            )
        }

        val o1Norm = (o1Int + ORIENTATION_OFFSET) - o1Neutral
        val o2Norm = (o2Int + ORIENTATION_OFFSET) - o2Neutral
        val o3Norm = (o3Int + ORIENTATION_OFFSET) - o3Neutral

        val pitchCombined = (o2Norm + o3Norm) / 2f
        val yawCombined = (o2Norm - o3Norm) / 2f

        val pitchDeg = (pitchCombined / 32000f * 180f).coerceIn(-90f, 90f)
        val yawDeg = (yawCombined / 32000f * 180f).coerceIn(-90f, 90f)
        val rollDeg = (o1Norm.toFloat() / 32000f * 180f).coerceIn(-90f, 90f)

        val pitchDeltaRaw = pitchCombined.roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()
        val yawDeltaRaw = yawCombined.roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()

        return HeadMotionFrame(
            isCalibrated = true,
            pitchDeg = pitchDeg,
            yawDeg = yawDeg,
            rollDeg = rollDeg,
            horizontalAccel = hAccel,
            verticalAccel = vAccel,
            pitchDeltaRaw = pitchDeltaRaw,
            yawDeltaRaw = yawDeltaRaw,
            sampleCount = totalSamples,
            accelHistory = accelDeque.toList()
        )
    }

    fun recalibrate() {
        calibrationSamples.clear()
        calibrated = false
        o1Neutral = 19000
        o2Neutral = 0
        o3Neutral = 0
    }

    fun reset() {
        recalibrate()
        accelDeque.clear()
        totalSamples = 0L
    }

    private fun calibrateFromSamples() {
        if (calibrationSamples.isEmpty()) return
        o1Neutral = calibrationSamples.map { it.first + ORIENTATION_OFFSET }.average().roundToInt()
        o2Neutral = calibrationSamples.map { it.second + ORIENTATION_OFFSET }.average().roundToInt()
        o3Neutral = calibrationSamples.map { it.third + ORIENTATION_OFFSET }.average().roundToInt()
        calibrated = true
    }

    companion object {
        const val DEFAULT_CALIBRATION_SAMPLES = 10
        const val DEFAULT_MAX_HISTORY = 80
        private const val ORIENTATION_OFFSET = 5500
    }
}
