#!/usr/bin/env python3
"""
End-to-end simulation of Transferer data transfer
Simulates encoding, transmission, and decoding without actual camera
"""

import time
import sys

SYNC_BYTE = 0xAA
SYNC_COUNT = 6
START_DELIMITER = 0x55


def compute_checksum(data: bytes) -> int:
    return sum(data) & 0xFF


def encode_message(text: str) -> bytes:
    """Encode text into transferable frame"""
    data = text.encode('utf-8')
    length = len(data)
    checksum = compute_checksum(data)

    packet = bytes([length]) + data + bytes([checksum])
    frame = bytes([SYNC_BYTE] * SYNC_COUNT) + bytes([START_DELIMITER]) + packet

    return frame


def bytes_to_bit_stream(data: bytes) -> list:
    """Convert bytes to bit stream (MSB first)"""
    bits = []
    for byte in data:
        for i in range(7, -1, -1):
            bits.append((byte >> i) & 1)
    return bits


def bit_stream_to_bytes(bits: list) -> bytes:
    """Convert bit stream back to bytes"""
    result = bytearray()
    for i in range(0, len(bits) - 7, 8):
        byte = 0
        for j in range(8):
            byte = (byte << 1) | bits[i + j]
        result.append(byte)
    return bytes(result)


def simulate_grid_display(bits: list, grid_size: int = 8, delay: float = 0.1):
    """Simulate displaying bits on a grid"""
    frames = []
    for i in range(0, len(bits), grid_size):
        frame = bits[i:i + grid_size]
        if len(frame) < grid_size:
            frame.extend([0] * (grid_size - len(frame)))
        frames.append(frame)
    return frames


def visualize_frame(frame: list, frame_num: int, total: int):
    """Visualize a single frame as a grid"""
    print(f"\nFrame {frame_num}/{total}:")
    print("-" * 20)

    for i in range(0, len(frame), 2):
        row = frame[i:i+2]
        row_str = " ".join(["█" if bit else " " for bit in row])
        print(f"| {row_str} |")

    print("-" * 20)


def decode_frame(frame: bytes) -> dict:
    """Decode a received frame"""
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


def run_simulation(text: str, show_frames: bool = False):
    """Run complete transfer simulation"""
    print("=" * 70)
    print("Transferer - End-to-End Simulation")
    print("=" * 70)
    print(f"\nOriginal message: '{text}'")
    print(f"Length: {len(text.encode('utf-8'))} bytes\n")

    print("[1] ENCODING")
    print("-" * 70)
    encoded = encode_message(text)
    print(f"Encoded frame: {len(encoded)} bytes")
    print(f"Hex: {encoded.hex()}")

    print("\n[2] BIT STREAM CONVERSION")
    print("-" * 70)
    bit_stream = bytes_to_bit_stream(encoded)
    print(f"Total bits: {len(bit_stream)}")
    print(f"First 32 bits: {bit_stream[:32]}")

    print("\n[3] GRID FRAMING (2x4 grid = 8 bits per frame)")
    print("-" * 70)
    frames = simulate_grid_display(bit_stream, grid_size=8)
    print(f"Total frames: {len(frames)}")

    if show_frames:
        print("\nDisplaying all frames:")
        for i, frame in enumerate(frames, 1):
            visualize_frame(frame, i, len(frames))
            time.sleep(0.05)

    print("\n[4] SIMULATED TRANSMISSION")
    print("-" * 70)
    print("Sending frames... (simulated)")
    for i in range(len(frames)):
        sys.stdout.write(f"\rProgress: [{('█' * (i+1))}{' ' * (len(frames)-i-1)}] {100*(i+1)//len(frames)}%")
        sys.stdout.flush()
        time.sleep(0.02)
    print("\n✓ Transmission complete")

    print("\n[5] RECEPTION & DECODING")
    print("-" * 70)

    received_bits = []
    for frame in frames:
        received_bits.extend(frame)

    received_bytes = bit_stream_to_bytes(received_bits)
    print(f"Received: {len(received_bytes)} bytes")

    decoded = decode_frame(received_bytes)

    print(f"Sync bytes detected: {decoded['sync_count']}")
    print(f"Start delimiter found: {decoded['start_found']}")
    print(f"Data length: {decoded['length']}")
    print(f"Received data: {decoded['data']}")
    print(f"Checksum valid: {decoded['valid']}")

    if decoded['valid']:
        received_text = decoded['data'].decode('utf-8')
        print(f"\n✓ SUCCESS! Decoded message: '{received_text}'")

        if received_text == text:
            print("✓ Message matches original!")
        else:
            print(f"✗ Message mismatch!")
            print(f"  Expected: '{text}'")
            print(f"  Received: '{received_text}'")
    else:
        print("\n✗ FAILED! Checksum invalid or decoding error")

    print("\n" + "=" * 70)
    return decoded['valid']


def main():
    test_messages = [
        "Hello, World!",
        "Transferer Test",
        "A",
        "12345",
        "The quick brown fox",
    ]

    print("\nSelect mode:")
    print("1. Quick test (all messages)")
    print("2. Interactive (enter your own)")
    print("3. Detailed (show all frames)")

    choice = input("\nEnter choice (1-3): ").strip()

    if choice == "1":
        print("\n" + "=" * 70)
        print("RUNNING QUICK TESTS")
        print("=" * 70)

        all_passed = True
        for msg in test_messages:
            print(f"\n{'='*70}")
            print(f"Testing: '{msg}'")
            print(f"{'='*70}")

            success = run_simulation(msg, show_frames=False)
            if not success:
                all_passed = False

        print("\n" + "=" * 70)
        if all_passed:
            print("✓ ALL TESTS PASSED!")
        else:
            print("✗ SOME TESTS FAILED")
        print("=" * 70)

    elif choice == "2":
        text = input("\nEnter message to simulate: ").strip()
        if text:
            run_simulation(text, show_frames=True)
        else:
            print("No message entered")

    elif choice == "3":
        text = input("\nEnter message (will show all frames): ").strip() or "Demo"
        run_simulation(text, show_frames=True)

    else:
        print("Invalid choice, running quick test...")
        run_simulation("Hello", show_frames=False)


if __name__ == "__main__":
    main()