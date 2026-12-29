package com.alinagari.transfrer_android

/**
 * Collapses the many camera samples taken per transmitted frame into one byte.
 *
 * The camera samples far faster than the sender refreshes, so raw samples contain many
 * duplicates of the same frame. A byte is emitted when it has been seen [requiredSamples]
 * times in a row and either
 *  - the value changed, which means a new frame started, or
 *  - the run lasted longer than the sender's frame period, which means the same byte was
 *    sent twice in a row.
 *
 * The frame period is not known up front. It is estimated from the gaps between value
 * changes at sample level (which happen exactly on frame boundaries) and the smallest
 * plausible gap wins, so a run of identical bytes cannot inflate the estimate.
 */
class ByteStabilizer(
    private val requiredSamples: Int = 2,
    private val minCommitGapMs: Long = 50,
    private val repeatFactor: Float = DEFAULT_REPEAT_FACTOR
) {

    private val noValue = Int.MIN_VALUE

    private var candidate = noValue
    private var runSamples = 0
    private var runStartMs = 0L
    private var lastCommitMs = Long.MIN_VALUE
    private var lastCommitted = noValue
    private var lastTransitionMs = Long.MIN_VALUE

    private val recentPeriods = ArrayList<Long>(MAX_PERIOD_SAMPLES)

    /** Best guess of the sender's frame duration in milliseconds. */
    val framePeriodMs: Long
        get() = recentPeriods.minOrNull() ?: 0L

    fun accept(value: Int, nowMs: Long): Int? {
        if (value == candidate) {
            runSamples++
        } else {
            candidate = value
            runSamples = 1
            runStartMs = nowMs
            if (lastTransitionMs != Long.MIN_VALUE) recordPeriod(nowMs - lastTransitionMs)
            lastTransitionMs = nowMs
        }

        if (runSamples < requiredSamples) return null

        val gap = if (lastCommitMs == Long.MIN_VALUE) Long.MAX_VALUE else nowMs - lastCommitMs
        if (gap < minCommitGapMs) return null

        if (value == lastCommitted) {
            val timeout = repeatTimeoutMs() ?: return null
            if (nowMs - runStartMs < timeout) return null
        }

        lastCommitMs = nowMs
        lastCommitted = value
        runStartMs = nowMs
        return value
    }

    fun reset() {
        candidate = noValue
        runSamples = 0
        runStartMs = 0L
        lastCommitMs = Long.MIN_VALUE
        lastCommitted = noValue
        lastTransitionMs = Long.MIN_VALUE
        recentPeriods.clear()
    }

    /** Null until the frame period has been observed, so repeats are never guessed at. */
    private fun repeatTimeoutMs(): Long? {
        val period = framePeriodMs.takeIf { it > 0 } ?: return null
        return (period * repeatFactor).toLong().coerceIn(MIN_REPEAT_MS, MAX_REPEAT_MS)
    }

    private fun recordPeriod(measured: Long) {
        if (measured < MIN_PERIOD_MS || measured > MAX_PERIOD_MS) return
        val current = framePeriodMs
        if (current > 0 && measured < current * MIN_PERIOD_RATIO) return
        recentPeriods.add(measured)
        if (recentPeriods.size > MAX_PERIOD_SAMPLES) recentPeriods.removeAt(0)
    }

    private companion object {
        const val DEFAULT_REPEAT_FACTOR = 1.1f
        const val MIN_REPEAT_MS = 90L
        const val MAX_REPEAT_MS = 1200L
        const val MIN_PERIOD_MS = 60L
        const val MAX_PERIOD_MS = 1500L
        const val MIN_PERIOD_RATIO = 0.5f
        const val MAX_PERIOD_SAMPLES = 6
    }
}