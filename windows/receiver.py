import cv2
import numpy as np
import time
import sys
from enum import Enum
from dataclasses import dataclass
from typing import List, Optional, Tuple


class ReceiverState(Enum):
    WAITING = "Waiting for signal..."
    SYNCING = "Syncing..."
    RECEIVING = "Receiving data..."
    COMPLETE = "Transfer complete"
    ERROR = "Error"


@dataclass
class TransferState:
    state: ReceiverState = ReceiverState.WAITING
    bits_buffer: bytearray = None
    sync_count: int = 0
    expected_length: int = 0
    received_data: bytes = b""
    checksum: int = 0
    frame_count: int = 0
    error_message: str = ""

    def __post_init__(self):
        if self.bits_buffer is None:
            self.bits_buffer = bytearray()


SYNC_BYTE = 0xAA
SYNC_COUNT = 6
START_DELIMITER = 0x55


class BitGridReceiver:
    def __init__(self, grid_cols: int = 2, grid_rows: int = 4):
        self.cols = grid_cols
        self.rows = grid_rows
        self.grid_size = self.cols * self.rows
        self.state = TransferState()
        self.cap: Optional[cv2.VideoCapture] = None

    def open_camera(self, camera_index: int = 0) -> bool:
        self.cap = cv2.VideoCapture(camera_index)
        if not self.cap.isOpened():
            return False

        self.cap.set(cv2.CAP_PROP_FRAME_WIDTH, 1280)
        self.cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 720)
        return True

    def detect_grid(self, frame: np.ndarray) -> Optional[Tuple[np.ndarray, Tuple[int, int, int, int]]]:
        gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)

        _, thresh = cv2.threshold(gray, 127, 255, cv2.THRESH_BINARY)

        contours, _ = cv2.findContours(thresh, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)

        if not contours:
            return None

        largest_contour = max(contours, key=cv2.contourArea)
        x, y, w, h = cv2.boundingRect(largest_contour)

        if w < 100 or h < 100:
            return None

        aspect_ratio = w / h
        expected_ratio = self.cols / self.rows

        if abs(aspect_ratio - expected_ratio) > 0.5:
            return None

        grid_region = frame[y:y+h, x:x+w]
        return grid_region, (x, y, w, h)

    def sample_grid_bits(self, grid_region: np.ndarray) -> List[int]:
        bits = []

        cell_height = grid_region.shape[0] // self.rows
        cell_width = grid_region.shape[1] // self.cols

        for row in range(self.rows):
            for col in range(self.cols):
                y_start = row * cell_height + cell_height // 4
                y_end = (row + 1) * cell_height - cell_height // 4
                x_start = col * cell_width + cell_width // 4
                x_end = (col + 1) * cell_width - cell_width // 4

                cell = grid_region[y_start:y_end, x_start:x_end]

                if cell.size == 0:
                    bits.append(0)
                    continue

                gray_cell = cv2.cvtColor(cell, cv2.COLOR_BGR2GRAY)
                avg_brightness = np.mean(gray_cell)

                bit = 1 if avg_brightness > 127 else 0
                bits.append(bit)

        return bits

    def bits_to_byte(self, bits: List[int]) -> int:
        byte = 0
        for i, bit in enumerate(bits[:8]):
            byte = (byte << 1) | bit
        return byte

    def process_frame(self, frame: np.ndarray) -> bool:
        result = self.detect_grid(frame)
        if result is None:
            return False

        grid_region, bbox = result
        bits = self.sample_grid_bits(grid_region)

        if len(bits) < 8:
            return False

        self.state.frame_count += 1

        byte_value = self.bits_to_byte(bits[:8])

        if self.state.state == ReceiverState.WAITING:
            if byte_value == SYNC_BYTE:
                self.state.sync_count += 1
                self.state.state = ReceiverState.SYNCING
                print(f"Sync detected: {self.state.sync_count}/{SYNC_COUNT}")
            return True

        if self.state.state == ReceiverState.SYNCING:
            if byte_value == SYNC_BYTE:
                self.state.sync_count += 1
                if self.state.sync_count >= SYNC_COUNT:
                    self.state.state = ReceiverState.RECEIVING
                    print("Sync complete, starting data reception...")
            elif byte_value == START_DELIMITER:
                self.state.state = ReceiverState.RECEIVING
                print("Start delimiter found, receiving data...")
            else:
                self.state.sync_count = 0
                self.state.state = ReceiverState.WAITING
            return True

        if self.state.state == ReceiverState.RECEIVING:
            self.state.bits_buffer.append(byte_value)

            if len(self.state.bits_buffer) == 1:
                self.state.expected_length = byte_value
                print(f"Expected data length: {self.state.expected_length} bytes")

            elif len(self.state.bits_buffer) > 1:
                data_index = len(self.state.bits_buffer) - 2

                if data_index < self.state.expected_length:
                    self.state.received_data += bytes([byte_value])
                else:
                    self.state.checksum = byte_value
                    self.verify_and_complete()

            return True

        return False

    def verify_and_complete(self):
        calculated_checksum = sum(self.state.received_data) & 0xFF

        if calculated_checksum == self.state.checksum:
            self.state.state = ReceiverState.COMPLETE
            print(f"\n{'='*50}")
            print("Transfer successful!")
            print(f"Received {len(self.state.received_data)} bytes")
            print(f"Data: {self.state.received_data.decode('utf-8', errors='replace')}")
            print(f"{'='*50}\n")
        else:
            self.state.state = ReceiverState.ERROR
            self.state.error_message = f"Checksum mismatch! Expected {self.state.checksum}, got {calculated_checksum}"
            print(f"Error: {self.state.error_message}")

    def run(self):
        if not self.open_camera():
            print("Error: Could not open camera")
            return

        print("Starting receiver...")
        print("Press 'q' to quit, 'r' to reset")

        while True:
            ret, frame = self.cap.read()
            if not ret:
                break

            self.process_frame(frame)

            display = frame.copy()

            result = self.detect_grid(frame)
            if result:
                _, (x, y, w, h) = result
                cv2.rectangle(display, (x, y), (x + w, y + h), (0, 255, 0), 2)

            cv2.putText(display, self.state.state.value, (10, 30),
                       cv2.FONT_HERSHEY_SIMPLEX, 1, (255, 255, 255), 2)
            cv2.putText(display, f"Frames: {self.state.frame_count}", (10, 70),
                       cv2.FONT_HERSHEY_SIMPLEX, 0.7, (255, 255, 255), 2)

            if self.state.state == ReceiverState.RECEIVING:
                cv2.putText(display, f"Received: {len(self.state.received_data)}/{self.state.expected_length}",
                           (10, 110), cv2.FONT_HERSHEY_SIMPLEX, 0.7, (0, 255, 0), 2)

            cv2.imshow('Transferer Receiver', display)

            key = cv2.waitKey(1) & 0xFF
            if key == ord('q'):
                break
            elif key == ord('r'):
                self.state = TransferState()
                print("Reset")

        self.cap.release()
        cv2.destroyAllWindows()

        if self.state.state == ReceiverState.COMPLETE:
            return self.state.received_data
        return None


def main():
    print("="*50)
    print("Transferer - Optical Data Receiver")
    print("="*50)
    print("\nPoint camera at sender's screen...")
    print("Controls:")
    print("  'q' - Quit")
    print("  'r' - Reset\n")

    receiver = BitGridReceiver(grid_cols=2, grid_rows=4)
    data = receiver.run()

    if data:
        print(f"\nReceived data: {data.decode('utf-8', errors='replace')}")

        save = input("\nSave to file? (y/n): ").strip().lower()
        if save == 'y':
            filename = input("Filename (default: received.txt): ").strip() or "received.txt"
            with open(filename, 'wb') as f:
                f.write(data)
            print(f"Saved to {filename}")


if __name__ == "__main__":
    main()