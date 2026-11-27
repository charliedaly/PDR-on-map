package com.example.irishhike.ekf

import com.example.irishhike.data.EkfState
import com.example.irishhike.data.Estimate
import com.example.irishhike.data.Vector2D
import com.example.irishhike.util.CoordinateUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class EkfConfig(
    val initialPosVariance: Double = 25.0,
    val initialVelVariance: Double = 0.10,
    val initialStrideVariance: Double = 0.02,
    val initialBiasVariance: Double = 0.10,
    val minStrideMeters: Double = 0.45,
    val maxStrideMeters: Double = 1.25,
    val defaultStrideMeters: Double = 0.75
)

class PdrEkfEngine(val config: EkfConfig = EkfConfig()) {

    // State: [x, y, vx, vy, stride, compassBias]
    private var posX: Double = 0.0
    private var posY: Double = 0.0
    private var velX: Double = 0.0
    private var velY: Double = 0.0
    private var strideMeters: Double = config.defaultStrideMeters
    private var compassBiasRad: Double = 0.0

    // Altitude & Slope tracking
    private var altitudeMeters: Double = 0.0
    private var lastAltitudeTimestampMs: Long = 0L
    private var climbRateMps: Double = 0.0

    // Variances
    private var varPosX: Double = config.initialPosVariance
    private var varPosY: Double = config.initialPosVariance
    private var varVelX: Double = config.initialVelVariance
    private var varVelY: Double = config.initialVelVariance
    private var varStride: Double = config.initialStrideVariance
    private var varBias: Double = config.initialBiasVariance

    private var isInitializedWithGps = false
    val isInitialized: Boolean get() = isInitializedWithGps

    private var lastStepTimestampMs: Long = 0L
    private var lastGpsTimestampMs: Long = 0L
    private var currentHeadingRad: Double = 0.0
    private var lastRawSensorHeadingRad: Double = 0.0
    private var isHeadingInitialized = false

    private var prevGpsX: Double? = null
    private var prevGpsY: Double? = null
    private var prevGpsTimeMs: Long = 0L

    private var anchorGpsX: Double = 0.0
    private var anchorGpsY: Double = 0.0
    private var hasAnchor: Boolean = false
    private var stepsInBaseline: Int = 0
    private var rawHeadingSinSum: Double = 0.0
    private var rawHeadingCosSum: Double = 0.0

    private var stepCount: Int = 0
    private var gpsFixCount: Int = 0

    val stateX: Double get() = posX
    val stateY: Double get() = posY
    val stateVx: Double get() = velX
    val stateVy: Double get() = velY
    val strideLength: Double get() = strideMeters
    val compassBias: Double get() = compassBiasRad

    init {
        reset()
    }

    fun reset() {
        posX = 0.0
        posY = 0.0
        velX = 0.0
        velY = 0.0
        strideMeters = config.defaultStrideMeters
        compassBiasRad = 0.0
        altitudeMeters = 0.0
        lastAltitudeTimestampMs = 0L
        climbRateMps = 0.0

        varPosX = config.initialPosVariance
        varPosY = config.initialPosVariance
        varVelX = config.initialVelVariance
        varVelY = config.initialVelVariance
        varStride = config.initialStrideVariance
        varBias = config.initialBiasVariance

        isInitializedWithGps = false
        lastStepTimestampMs = 0L
        lastGpsTimestampMs = 0L
        currentHeadingRad = 0.0
        lastRawSensorHeadingRad = 0.0
        isHeadingInitialized = false
        prevGpsX = null
        prevGpsY = null
        prevGpsTimeMs = 0L

        resetBaseline()
        stepCount = 0
        gpsFixCount = 0
    }

    @Synchronized
    fun onAltitudeUpdate(newAltitudeMeters: Double, timestampMs: Long = System.currentTimeMillis()) {
        if (lastAltitudeTimestampMs > 0L && timestampMs > lastAltitudeTimestampMs) {
            val dtSec = ((timestampMs - lastAltitudeTimestampMs) / 1000.0).coerceIn(0.5, 10.0)
            val deltaH = newAltitudeMeters - altitudeMeters
            val instantClimbRate = deltaH / dtSec
            climbRateMps += 0.20 * (instantClimbRate - climbRateMps)
        }
        altitudeMeters = newAltitudeMeters
        lastAltitudeTimestampMs = timestampMs
    }

    @Synchronized
    fun setHeadingRad(headingRad: Double) {
        if (headingRad.isNaN() || headingRad.isInfinite()) return
        val normalized = normalizeAngleRad(headingRad)
        if (!isHeadingInitialized) {
            isHeadingInitialized = true
            currentHeadingRad = normalized
        } else {
            val diff = normalizeAngleRad(normalized - currentHeadingRad)
            currentHeadingRad = normalizeAngleRad(currentHeadingRad + 0.25 * diff)
        }
    }

    @JvmOverloads
    @Synchronized
    fun predict(dtSec: Double = 1.0, currentEventTimeMs: Long = 0L): EkfState {
        if (!isInitializedWithGps) return getEkfState()

        val clampedDt = dtSec.coerceIn(0.01, 2.0)
        val now = if (currentEventTimeMs > 0L) currentEventTimeMs else System.currentTimeMillis()
        val timeSinceStepSec = if (lastStepTimestampMs > 0L) {
            ((now - lastStepTimestampMs) / 1000.0).coerceAtLeast(0.0)
        } else {
            2.0
        }

        if (timeSinceStepSec > 1.5) {
            val decay = exp(-3.0 * clampedDt)
            velX *= decay
            velY *= decay
        }

        varPosX += 0.05 * clampedDt
        varPosY += 0.05 * clampedDt

        return getEkfState()
    }

    @Synchronized
    fun onStepDetected(headingRawRad: Double, timestampMs: Long) {
        if (!isInitializedWithGps) return
        if (headingRawRad.isNaN() || headingRawRad.isInfinite()) return

        stepCount++
        lastRawSensorHeadingRad = headingRawRad

        val effectiveHeading = normalizeAngleRad(headingRawRad - compassBiasRad)
        setHeadingRad(effectiveHeading)

        val dtStepSec = if (lastStepTimestampMs > 0L) {
            ((timestampMs - lastStepTimestampMs) / 1000.0).coerceIn(0.25, 2.0)
        } else {
            0.65
        }
        lastStepTimestampMs = timestampMs

        // Slope-aware stride scaling from barometer
        val horizontalSpeed = hypot(velX, velY).coerceAtLeast(0.5)
        val slopeGrade = (climbRateMps / horizontalSpeed).coerceIn(-0.40, 0.50)
        val slopeFactor = (1.0 - (slopeGrade * 0.70)).coerceIn(0.60, 1.15)
        val effectiveStepLength = strideMeters * slopeFactor

        val dX = effectiveStepLength * sin(currentHeadingRad)
        val dY = effectiveStepLength * cos(currentHeadingRad)

        posX += dX
        posY += dY

        velX = dX / dtStepSec
        velY = dY / dtStepSec

        varPosX += 0.04
        varPosY += 0.04

        stepsInBaseline++
        rawHeadingSinSum += sin(headingRawRad)
        rawHeadingCosSum += cos(headingRawRad)
    }

    @Synchronized
    fun onGpsHeadingUpdate(gpsBearingRad: Double) {
        if (!isHeadingInitialized) {
            currentHeadingRad = gpsBearingRad
            isHeadingInitialized = true
            return
        }

        val observedBias = normalizeAngleRad(lastRawSensorHeadingRad - gpsBearingRad)
        val diff = normalizeAngleRad(observedBias - compassBiasRad)
        compassBiasRad = normalizeAngleRad(compassBiasRad + 0.08 * diff)
    }

    @Synchronized
    fun onGpsFix(
        lat: Double,
        lon: Double,
        accuracyMeters: Float,
        activeIntervalMs: Long = 1000L,
        timestampMs: Long = System.currentTimeMillis()
    ): EkfState {
        gpsFixCount++
        lastGpsTimestampMs = timestampMs

        val gpsLocation = CoordinateUtils.latLonToMetric(lat, lon)

        if (!isInitializedWithGps) {
            posX = gpsLocation.x
            posY = gpsLocation.y
            velX = 0.0
            velY = 0.0
            prevGpsX = gpsLocation.x
            prevGpsY = gpsLocation.y
            prevGpsTimeMs = timestampMs
            anchorGpsX = gpsLocation.x
            anchorGpsY = gpsLocation.y
            hasAnchor = true
            strideMeters = config.defaultStrideMeters
            compassBiasRad = 0.0
            varPosX = (accuracyMeters * accuracyMeters).toDouble().coerceIn(4.0, 64.0)
            varPosY = varPosX
            isInitializedWithGps = true
            resetBaseline(gpsLocation.x, gpsLocation.y)
            return getEkfState(activeIntervalMs)
        }

        val deltaX = gpsLocation.x - posX
        val deltaY = gpsLocation.y - posY
        val distanceToGps = hypot(deltaX, deltaY)

        val pX = prevGpsX
        val pY = prevGpsY
        if (pX != null && pY != null && prevGpsTimeMs > 0L) {
            val gpsDisplacement = hypot(gpsLocation.x - pX, gpsLocation.y - pY)
            val dtSec = ((timestampMs - prevGpsTimeMs) / 1000.0).coerceIn(0.2, 5.0)
            val gpsSpeedMps = gpsDisplacement / dtSec

            // CRITICAL: Only calibrate heading/bias from GPS if the hiker is actively walking
            // Prevents stationary GPS jitter from corrupting compass bias
            val isActivelyWalking = (stepCount > 0 && (timestampMs - lastStepTimestampMs <= 2500L))

            if (isActivelyWalking && gpsDisplacement >= 2.0 && accuracyMeters <= 10.0f && gpsSpeedMps >= 0.5) {
                val gpsCourseRad = atan2(gpsLocation.x - pX, gpsLocation.y - pY)
                onGpsHeadingUpdate(gpsCourseRad)
            } else if (stepCount == 0 && gpsDisplacement >= 2.5 && accuracyMeters <= 8.0f && gpsSpeedMps >= 0.6) {
                // If replaying GPX with no steps, follow GPS Course Over Ground without corrupting bias
                val gpsCourseRad = atan2(gpsLocation.x - pX, gpsLocation.y - pY)
                setHeadingRad(gpsCourseRad)
                velX = gpsSpeedMps * sin(gpsCourseRad)
                velY = gpsSpeedMps * cos(gpsCourseRad)
            }
        }
        prevGpsX = gpsLocation.x
        prevGpsY = gpsLocation.y
        prevGpsTimeMs = timestampMs

        if (distanceToGps > 25.0 && accuracyMeters <= 15.0f) {
            posX = gpsLocation.x
            posY = gpsLocation.y
            varPosX = (accuracyMeters * accuracyMeters).toDouble().coerceIn(4.0, 36.0)
            varPosY = varPosX
            resetBaseline(gpsLocation.x, gpsLocation.y)
            return getEkfState(activeIntervalMs)
        }

        val rVar = (accuracyMeters * accuracyMeters).toDouble().coerceAtLeast(4.0)

        val sX = varPosX + rVar
        val kX = (varPosX / sX).coerceIn(0.15, 0.85)
        posX += kX * deltaX
        varPosX = (1.0 - kX) * varPosX

        val sY = varPosY + rVar
        val kY = (varPosY / sY).coerceIn(0.15, 0.85)
        posY += kY * deltaY
        varPosY = (1.0 - kY) * varPosY

        varPosX = varPosX.coerceIn(1.0, 100.0)
        varPosY = varPosY.coerceIn(1.0, 100.0)

        if (!hasAnchor) {
            resetBaseline(gpsLocation.x, gpsLocation.y)
        } else if (accuracyMeters <= 12.0f) {
            val baselineGpsDist = hypot(gpsLocation.x - anchorGpsX, gpsLocation.y - anchorGpsY)

            if (baselineGpsDist >= 7.0 && stepsInBaseline >= 6) {
                val meanSin = rawHeadingSinSum / stepsInBaseline
                val meanCos = rawHeadingCosSum / stepsInBaseline
                val pathStraightness = hypot(meanSin, meanCos)

                if (pathStraightness >= 0.82) {
                    val trueGpsBearing = atan2(gpsLocation.x - anchorGpsX, gpsLocation.y - anchorGpsY)
                    val avgRawHeading = atan2(meanSin, meanCos)

                    val measuredStride = baselineGpsDist / stepsInBaseline
                    val clampedStride = measuredStride.coerceIn(config.minStrideMeters, config.maxStrideMeters)
                    val strideWeight = (0.20 * (1.0 - (accuracyMeters / 15.0))).coerceIn(0.05, 0.20)
                    strideMeters += strideWeight * (clampedStride - strideMeters)
                    strideMeters = strideMeters.coerceIn(config.minStrideMeters, config.maxStrideMeters)
                    varStride = (varStride * 0.95 + 0.001).coerceIn(0.001, 0.05)

                    val observedBias = normalizeAngleRad(avgRawHeading - trueGpsBearing)
                    val biasError = normalizeAngleRad(observedBias - compassBiasRad)
                    val biasWeight = (0.15 * (1.0 - (accuracyMeters / 15.0))).coerceIn(0.03, 0.15)
                    compassBiasRad = normalizeAngleRad(compassBiasRad + biasWeight * biasError)
                    varBias = (varBias * 0.95 + 0.002).coerceIn(0.002, 0.10)
                }

                resetBaseline(gpsLocation.x, gpsLocation.y)
            }
        }

        return getEkfState(activeIntervalMs)
    }

    private fun resetBaseline(newAnchorX: Double = posX, newAnchorY: Double = posY) {
        anchorGpsX = newAnchorX
        anchorGpsY = newAnchorY
        hasAnchor = true
        stepsInBaseline = 0
        rawHeadingSinSum = 0.0
        rawHeadingCosSum = 0.0
    }

    fun getEkfState(activeIntervalMs: Long = 1000L): EkfState {
        val posVarCombined = sqrt(varPosX * varPosX + varPosY * varPosY)
        val speed = hypot(velX, velY)

        val bearingVar = when {
            speed < 0.3 -> 0.05
            speed < 0.8 -> 0.02
            else -> 0.008
        }

        val stateTimestamp = maxOf(lastGpsTimestampMs, lastStepTimestampMs)
        val finalTimestampMs = if (stateTimestamp > 0L) stateTimestamp else System.currentTimeMillis()

        return EkfState(
            timestampMs = finalTimestampMs,
            position = Estimate(Vector2D(posX, posY), posVarCombined),
            velocity = Estimate(Vector2D(velX, velY), 0.05),
            bearingRad = Estimate(currentHeadingRad, bearingVar),
            compassBiasRad = Estimate(compassBiasRad, varBias),
            strideLengthMeters = Estimate(strideMeters, varStride),
            altitudeMeters = altitudeMeters,
            stepCount = stepCount,
            gpsFixCount = gpsFixCount,
            activeGpsIntervalMs = activeIntervalMs,
            isInitializedWithGps = isInitializedWithGps
        )
    }

    private fun normalizeAngleRad(angleRad: Double): Double {
        return atan2(sin(angleRad), cos(angleRad))
    }
}