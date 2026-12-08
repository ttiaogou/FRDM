package com.freedom.core.accessibility.gesture

import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

internal data class GestureCalibrationResult(
    val valid: Boolean,
    val message: String,
    val recommendedFrequencyHz: Float,
    val medianIntervalMs: Int,
    val p85IntervalMs: Int,
    val jitterPercent: Int,
    val intervalCount: Int,
    val completedTrialCount: Int
)

internal object GestureCalibration {
    private const val MIN_VALID_TRIALS = 3
    private const val MIN_INTERVAL_COUNT = 12
    private const val MIN_RECOMMENDED_FREQUENCY_HZ = 0.5f
    private const val MAX_RECOMMENDED_FREQUENCY_HZ = 10f
    private const val SAMPLES_PER_OFFSET_CYCLE = 4f
    private const val SAFETY_FACTOR = 0.80f

    fun estimateFrequencyHz(sampleIntervalMs: Float): Float? {
        if (!sampleIntervalMs.isFinite() || sampleIntervalMs <= 0f) return null
        return min(
            (1000f / (sampleIntervalMs * SAMPLES_PER_OFFSET_CYCLE)) * SAFETY_FACTOR,
            MAX_RECOMMENDED_FREQUENCY_HZ
        ).coerceIn(MIN_RECOMMENDED_FREQUENCY_HZ, MAX_RECOMMENDED_FREQUENCY_HZ)
    }

    fun evaluateSamples(trials: List<List<Long>>): GestureCalibrationResult {
        val usableTrials = trials
            .map { values -> values.distinct().sorted() }
            .filter { it.size >= 5 }

        if (usableTrials.size < MIN_VALID_TRIALS) {
            return invalidResult(
                "有效测试轨迹不足：只收到 ${usableTrials.size} 组完整轨迹，" +
                    "至少需要 $MIN_VALID_TRIALS 组。"
            )
        }

        val intervals = usableTrials
            .flatMap { times ->
                times.zipWithNext { first, second -> second - first }
            }.filter { it in 1L..250L }
            .map { it.toInt() }
            .sorted()

        if (intervals.size < MIN_INTERVAL_COUNT) {
            return invalidResult(
                "有效采样时间间隔不足：收到 ${intervals.size} 个，" +
                    "至少需要 $MIN_INTERVAL_COUNT 个。请重新采样。"
            )
        }

        val median = percentile(intervals, 0.50)
        val p85 = percentile(intervals, 0.85).coerceAtLeast(median)
        if (median <= 0 || p85 <= 0) {
            return invalidResult("采样时间戳无效，无法计算设备采样间隔。")
        }

        val jitterPercent = (((p85 - median).toFloat() / median.toFloat()) * 100f)
            .roundToInt()
            .coerceAtLeast(0)

        // Use the slower P85 interval, at least four received samples per wave cycle,
        // and an additional 20% margin. The result is intentionally capped at 10 Hz.
        val computed = (1_000f / (p85 * SAMPLES_PER_OFFSET_CYCLE)) * SAFETY_FACTOR
        val recommended = min(computed, MAX_RECOMMENDED_FREQUENCY_HZ)
            .coerceIn(MIN_RECOMMENDED_FREQUENCY_HZ, MAX_RECOMMENDED_FREQUENCY_HZ)

        return GestureCalibrationResult(
            valid = true,
            message = "设备轨迹采样已完成。",
            recommendedFrequencyHz = recommended,
            medianIntervalMs = median,
            p85IntervalMs = p85,
            jitterPercent = jitterPercent,
            intervalCount = intervals.size,
            completedTrialCount = usableTrials.size
        )
    }

    private fun percentile(
        sortedValues: List<Int>,
        fraction: Double
    ): Int {
        if (sortedValues.isEmpty()) return 0
        val index = ceil((sortedValues.size - 1) * fraction)
            .toInt()
            .coerceIn(0, sortedValues.lastIndex)
        return sortedValues[index]
    }

    private fun invalidResult(message: String) =
        GestureCalibrationResult(
            valid = false,
            message = message,
            recommendedFrequencyHz = 0f,
            medianIntervalMs = 0,
            p85IntervalMs = 0,
            jitterPercent = 0,
            intervalCount = 0,
            completedTrialCount = 0
        )
}
