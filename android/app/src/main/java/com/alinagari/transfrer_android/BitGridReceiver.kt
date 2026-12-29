package com.alinagari.transfrer_android

/**
 * Decodes the Transferer byte stream:
 * `[SYNC 0xAA x 6] [START 0x55] [LENGTH] [DATA...] [CHECKSUM]`
 *
 * Pure Kotlin state machine, independent of the camera, so it can be unit tested.
 */
class BitGridReceiver {

    enum class State { WAITING, SYNCING, HEADER, PAYLOAD, CHECKSUM, COMPLETE, ERROR }

    data class Snapshot(
        val state: State,
        val syncCount: Int,
        val receivedBytes: Int,
        val expectedBytes: Int,
        val frames: Int,
        val data: ByteArray,
        val error: String?
    )

    var state: State = State.WAITING
        private set
    var syncCount: Int = 0
        private set
    var expectedBytes: Int = 0
        private set
    var frames: Int = 0
        private set
    var error: String? = null
        private set

    private val data = ArrayList<Byte>()
    private var lastByteMs = 0L

    /** True while the receiver can still make progress on an in-flight transfer. */
    val isReceiving: Boolean
        get() = state == State.SYNCING || state == State.HEADER ||
            state == State.PAYLOAD || state == State.CHECKSUM

    val payload: ByteArray
        get() = ByteArray(data.size) { data[it] }

    /**
     * Feeds one decoded byte. Returns true when the byte advanced the state machine.
     */
    fun accept(byteValue: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        frames++
        lastByteMs = nowMs
        val value = byteValue and 0xFF

        return when (state) {
            State.WAITING -> {
                if (value == TransferProtocol.START_DELIMITER.toInt()) {
                    state = State.HEADER
                    true
                } else if (value == TransferProtocol.SYNC_BYTE.toInt()) {
                    syncCount = 1
                    state = State.SYNCING
                    true
                } else {
                    false
                }
            }

            State.SYNCING -> when {
                value == TransferProtocol.SYNC_BYTE.toInt() -> {
                    if (syncCount < TransferProtocol.SYNC_COUNT) syncCount++
                    true
                }
                value == TransferProtocol.START_DELIMITER.toInt() -> {
                    state = State.HEADER
                    true
                }
                else -> {
                    reset()
                    false
                }
            }

            State.HEADER -> {
                expectedBytes = value
                data.clear()
                state = if (expectedBytes == 0) State.CHECKSUM else State.PAYLOAD
                true
            }

            State.PAYLOAD -> {
                data.add(value.toByte())
                if (data.size >= expectedBytes) state = State.CHECKSUM
                true
            }

            State.CHECKSUM -> {
                val calculated = TransferProtocol.computeChecksum(payload).toInt() and 0xFF
                if (calculated == value) {
                    state = State.COMPLETE
                } else {
                    error = "Checksum mismatch (got %02X, expected %02X)".format(value, calculated)
                    state = State.ERROR
                }
                true
            }

            State.COMPLETE, State.ERROR -> false
        }
    }

    /**
     * Drops a stalled transfer so the receiver can lock onto the next signal.
     * [timeoutMs] is how long no progress is tolerated.
     */
    fun watchdog(nowMs: Long, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Boolean {
        if (!isReceiving) return false
        if (nowMs - lastByteMs < timeoutMs) return false
        val stalled = state
        reset()
        error = "Signal lost"
        state = State.WAITING
        return stalled != State.WAITING
    }

    fun reset() {
        state = State.WAITING
        syncCount = 0
        expectedBytes = 0
        frames = 0
        error = null
        data.clear()
        lastByteMs = 0L
    }

    fun snapshot(): Snapshot = Snapshot(
        state = state,
        syncCount = syncCount,
        receivedBytes = data.size,
        expectedBytes = expectedBytes,
        frames = frames,
        data = payload,
        error = error
    )

    companion object {
        const val DEFAULT_TIMEOUT_MS = 4000L
    }
}