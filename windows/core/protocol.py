"""
Transferer Protocol - Shared encoding/decoding logic

Frame format:
    [SYNC: 0xAA x 6] [START: 0x55] [LENGTH: 1 byte] [DATA: N bytes] [CHECKSUM: 1 byte]
"""

from typing import List, Tuple

SYNC_BYTE: int = 0xAA
SYNC_COUNT: int = 6
START_DELIMITER: int = 0x55


def compute_checksum(data: bytes) -> int:
    return sum(data) & 0xFF


def encode_message(text: str) -> bytes:
    data = text.encode("utf-8")
    length = len(data)
    checksum = compute_checksum(data)

    packet = bytes([length]) + data + bytes([checksum])
    frame = bytes([SYNC_BYTE] * SYNC_COUNT) + bytes([START_DELIMITER]) + packet
    return frame


def bytes_to_bits(data: bytes) -> List[int]:
    bits: List[int] = []
    for byte in data:
        for i in range(7, -1, -1):
            bits.append((byte >> i) & 1)
    return bits


def bits_to_bytes(bits: List[int]) -> bytes:
    result = bytearray()
    for i in range(0, len(bits) - 7, 8):
        byte = 0
        for j in range(8):
            byte = (byte << 1) | bits[i + j]
        result.append(byte)
    return bytes(result)


def decode_frame(frame: bytes) -> dict:
    result = {
        "sync_count": 0,
        "start_found": False,
        "length": 0,
        "data": b"",
        "checksum": 0,
        "valid": False,
    }

    idx = 0
    while idx < len(frame) and frame[idx] == SYNC_BYTE:
        result["sync_count"] += 1
        idx += 1

    if idx >= len(frame) or frame[idx] != START_DELIMITER:
        return result

    result["start_found"] = True
    idx += 1

    if idx >= len(frame):
        return result

    result["length"] = frame[idx]
    idx += 1

    if idx + result["length"] + 1 > len(frame):
        return result

    result["data"] = frame[idx : idx + result["length"]]
    idx += result["length"]
    result["checksum"] = frame[idx]
    idx += 1

    result["valid"] = compute_checksum(result["data"]) == result["checksum"]
    return result