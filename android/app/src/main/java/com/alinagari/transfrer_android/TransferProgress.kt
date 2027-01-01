package com.alinagari.transfrer_android

import android.os.SystemClock

/** Speed and time-left figures for a transfer in progress. */
class TransferProgress {

    private var startedAtMs = 0L
    private var first = 0

    @Volatile
    var seconds = 0f
        private set

    /** Bytes per second. */
    @Volatile
    var rate = 0f
        private set

    fun reset() {
        startedAtMs = 0L
        first = 0
        seconds = 0f
        rate = 0f
    }

    /** Call after every frame that added something. */
    fun update(assembler: Assembler) {
        val now = SystemClock.elapsedRealtime()
        val received = assembler.received
        if (startedAtMs == 0L || received < first) {
            startedAtMs = now
            first = received
        }
        seconds = (now - startedAtMs) / 1000f
        if (seconds > 0f) rate = (received - first) * assembler.blockSize / seconds
    }
}
