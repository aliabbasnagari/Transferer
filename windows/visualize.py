#!/usr/bin/env python3
"""
Visual demonstration of Transferer bit grid encoding
Shows how bytes are displayed as black/white grids
"""

import sys


def byte_to_grid_2x4(byte: int) -> list:
    """Convert a byte to a 2x4 grid (Android format)"""
    grid = []
    for row in range(4):
        row_bits = []
        for col in range(2):
            bit_index = row * 2 + col
            bit_position = 7 - bit_index
            bit = (byte >> bit_position) & 1
            row_bits.append(bit)
        grid.append(row_bits)
    return grid


def byte_to_grid_3x5(byte: int) -> list:
    """Convert a byte to a 3x5 grid (PC format) - uses first 8 bits"""
    grid = []
    for row in range(5):
        row_bits = []
        for col in range(3):
            bit_index = row * 3 + col
            if bit_index < 8:
                bit_position = 7 - bit_index
                bit = (byte >> bit_position) & 1
            else:
                bit = 0
            row_bits.append(bit)
        grid.append(row_bits)
    return grid


def print_grid(grid: list, title: str = ""):
    """Print a grid visualization"""
    if title:
        print(f"\n{title}")
        print("-" * 30)

    for row in grid:
        row_str = " ".join(["█" if bit else " " for bit in row])
        print(f"| {row_str} |")

    print("-" * 30)


def visualize_byte(byte: int):
    """Visualize a byte in both grid formats"""
    print(f"\n{'='*60}")
    print(f"Byte: 0x{byte:02X} ({byte:08b} binary) = {byte}")
    print(f"{'='*60}")

    grid_2x4 = byte_to_grid_2x4(byte)
    print_grid(grid_2x4, "2x4 Grid (Android - 8 bits)")

    grid_3x5 = byte_to_grid_3x5(byte)
    print_grid(grid_3x5, "3x5 Grid (PC - uses first 8 bits)")


def visualize_message(text: str):
    """Visualize an entire message"""
    data = text.encode('utf-8')

    print(f"\n{'='*60}")
    print(f"Message: '{text}'")
    print(f"Encoded as {len(data)} bytes")
    print(f"{'='*60}")

    for i, byte in enumerate(data):
        print(f"\nByte {i}: 0x{byte:02X} = '{chr(byte) if 32 <= byte < 127 else '?'}'")
        grid = byte_to_grid_2x4(byte)
        print_grid(grid)

        if i >= 4:
            print(f"\n... and {len(data) - 5} more bytes")
            break


def main():
    print("="*60)
    print("Transferer - Bit Grid Visualization")
    print("="*60)
    print("\n█ = Black (Bit 1)")
    print("  = White (Bit 0)")

    visualize_byte(0x48)  # 'H'
    visualize_byte(0xAA)  # Sync byte
    visualize_byte(0x55)  # Start delimiter
    visualize_byte(0xFF)  # All ones
    visualize_byte(0x00)  # All zeros

    visualize_message("Hi")

    print(f"\n{'='*60}")
    print("Grid Reading Order:")
    print("="*60)
    print("\n2x4 Grid (Android):")
    print("Row 0: [bit7] [bit6]")
    print("Row 1: [bit5] [bit4]")
    print("Row 2: [bit3] [bit2]")
    print("Row 3: [bit1] [bit0]")
    print("\nRead order: Left to right, top to bottom")
    print("MSB (bit 7) is first, LSB (bit 0) is last")


if __name__ == "__main__":
    main()