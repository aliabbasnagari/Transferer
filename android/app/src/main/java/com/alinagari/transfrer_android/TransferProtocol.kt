package com.alinagari.transfrer_android

import java.nio.ByteBuffer
import java.nio.ByteOrder

object TransferProtocol {

    const val SYNC_BYTE: Byte = 0xAA.toByte()
    const val SYNC_COUNT = 6
    const val START_DELIMITER: Byte = 0x55

    const val FRAME_SIZE = 8

    fun encodeMessage(data: ByteArray): ByteArray {
        val length = data.size
        val checksum = computeChecksum(data)

        val packet = ByteArray(1 + 1 + length + 1)
        packet[0] = length.toByte()
        System.arraycopy(data, 0, packet, 1, length)
        packet[packet.size - 1] = checksum

        val frame = ByteArray(SYNC_COUNT + 1 + 1 + packet.size)
        var idx = 0
        repeat(SYNC_COUNT) {
            frame[idx++] = SYNC_BYTE
        }
        frame[idx++] = START_DELIMITER
        System.arraycopy(packet, 0, frame, idx, packet.size)

        return frame
    }

    fun bytesToBitGrid(bytes: ByteArray, cols: Int, rows: Int): Array<BooleanArray> {
        val grid = Array(rows) { BooleanArray(cols) }
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val bitIndex = row * cols + col
                if (bitIndex < bytes.size * 8) {
                    val byteIndex = bitIndex / 8
                    val bitPosition = 7 - (bitIndex % 8)
                    grid[row][col] = ((bytes[byteIndex].toInt() shr bitPosition) and 1) == 1
                }
            }
        }
        return grid
    }

    fun computeChecksum(data: ByteArray): Byte {
        var sum = 0
        for (b in data) {
            sum += b.toInt() and 0xFF
        }
        return (sum and 0xFF).toByte()
    }

    fun textToBytes(text: String): ByteArray {
        return text.toByteArray(Charsets.UTF_8)
    }
}