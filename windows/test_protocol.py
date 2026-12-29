#!/usr/bin/env python3
"""
Test script for Transferer protocol encoding/decoding
"""

SYNC_BYTE = 0xAA
SYNC_COUNT = 6
START_DELIMITER = 0x55


def compute_checksum(data: bytes) -> int:
    return sum(data) & 0xFF


def encode_message(text: str) -> bytes:
    data = text.encode('utf-8')
    length = len(data)
    checksum = compute_checksum(data)

    packet = bytes([length]) + data + bytes([checksum])
    frame = bytes([SYNC_BYTE] * SYNC_COUNT) + bytes([START_DELIMITER]) + packet

    return frame


def bytes_to_bits(data: bytes) -> list:
    bits = []
    for byte in data:
        for i in range(7, -1, -1):
            bits.append((byte >> i) & 1)
    return bits


def bits_to_byte(bits: list) -> int:
    byte = 0
    for i, bit in enumerate(bits[:8]):
        byte = (byte << 1) | bit
    return byte


def decode_frame(frame: bytes) -> dict:
    """Decode a frame and extract the message"""
    result = {
        'sync_count': 0,
        'start_found': False,
        'length': 0,
        'data': b'',
        'checksum': 0,
        'valid': False
    }

    idx = 0

    while idx < len(frame) and frame[idx] == SYNC_BYTE:
        result['sync_count'] += 1
        idx += 1

    if idx < len(frame) and frame[idx] == START_DELIMITER:
        result['start_found'] = True
        idx += 1
    else:
        return result

    if idx >= len(frame):
        return result

    result['length'] = frame[idx]
    idx += 1

    if idx + result['length'] + 1 > len(frame):
        return result

    result['data'] = frame[idx:idx + result['length']]
    idx += result['length']

    result['checksum'] = frame[idx]
    idx += 1

    calculated = compute_checksum(result['data'])
    result['valid'] = (calculated == result['checksum'])

    return result


def test_protocol():
    print("=" * 60)
    print("Testing Transferer Protocol")
    print("=" * 60)

    test_messages = [
        "Hello",
        "Test 123",
        "Unicode: ñoño",
        "A" * 100,
    ]

    for msg in test_messages:
        print(f"\nTesting: '{msg[:30]}{'...' if len(msg) > 30 else ''}'")

        encoded = encode_message(msg)
        print(f"  Encoded: {len(encoded)} bytes")
        print(f"  Hex: {encoded[:20].hex()}...")

        decoded = decode_frame(encoded)

        print(f"  Sync count: {decoded['sync_count']}")
        print(f"  Start found: {decoded['start_found']}")
        print(f"  Length: {decoded['length']}")
        print(f"  Data: {decoded['data'][:30]}...")
        print(f"  Valid: {decoded['valid']}")

        assert decoded['sync_count'] == SYNC_COUNT, "Sync count mismatch"
        assert decoded['start_found'], "Start delimiter not found"
        assert decoded['length'] == len(msg.encode('utf-8')), "Length mismatch"
        assert decoded['data'] == msg.encode('utf-8'), "Data mismatch"
        assert decoded['valid'], "Checksum invalid"

    print("\n" + "=" * 60)
    print("All tests passed!")
    print("=" * 60)


def test_bit_conversion():
    print("\n" + "=" * 60)
    print("Testing Bit Conversion")
    print("=" * 60)

    test_bytes = [0x00, 0xFF, 0xAA, 0x55, 0x48, 0x65]

    for byte in test_bytes:
        bits = bytes_to_bits(bytes([byte]))
        recovered = bits_to_byte(bits)

        print(f"  Byte: 0x{byte:02X} -> Bits: {bits} -> Recovered: 0x{recovered:02X}")
        assert byte == recovered, f"Bit conversion failed for 0x{byte:02X}"

    print("\nAll bit conversion tests passed!")


if __name__ == "__main__":
    test_protocol()
    test_bit_conversion()