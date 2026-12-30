"""
Transferer protocol v2 - shared with the Android app (FrameCodec.kt).

A message is split into numbered chunks. Every picture shown on screen is one
self-contained frame:

    [ID] [INDEX] [TOTAL] [LENGTH] [PAYLOAD: 16 bytes] [CRC32: 4 bytes]

The sender loops over the frames, so the receiver may start at any time, miss
frames and see them in any order. ID is the low byte of the CRC32 of the whole
message and is checked again once all chunks have arrived.
"""

import zlib
from typing import List, Optional

GRID = 14            # data cells per side
TOTAL = GRID + 2     # including the black border ring
PAYLOAD_SIZE = 16
FRAME_BYTES = 4 + PAYLOAD_SIZE + 4
MAX_CHUNKS = 255
MAX_MESSAGE_BYTES = MAX_CHUNKS * PAYLOAD_SIZE


def _build_mask() -> List[int]:
    """Fixed LFSR pattern that keeps frames from being mostly one colour."""
    state, mask = 0xACE1, []
    for _ in range(GRID * GRID):
        bit = state & 1
        state >>= 1
        if bit:
            state ^= 0xB400
        mask.append(bit)
    return mask


MASK = _build_mask()


def encode_frames(data: bytes) -> List[bytes]:
    if not data:
        raise ValueError("Message is empty")
    if len(data) > MAX_MESSAGE_BYTES:
        raise ValueError(f"Message is {len(data)} bytes; the limit is {MAX_MESSAGE_BYTES}")

    message_id = zlib.crc32(data) & 0xFF
    chunks = [data[i:i + PAYLOAD_SIZE] for i in range(0, len(data), PAYLOAD_SIZE)]
    frames = []
    for index, chunk in enumerate(chunks):
        body = bytes([message_id, index, len(chunks), len(chunk)])
        body += chunk.ljust(PAYLOAD_SIZE, b"\0")
        frames.append(body + zlib.crc32(body).to_bytes(4, "big"))
    return frames


def is_valid_frame(frame: bytes) -> bool:
    if len(frame) != FRAME_BYTES:
        return False
    index, total, length = frame[1], frame[2], frame[3]
    if total < 1 or index >= total or not 1 <= length <= PAYLOAD_SIZE:
        return False
    return zlib.crc32(frame[:-4]) == int.from_bytes(frame[-4:], "big")


def frame_to_cells(frame: bytes) -> List[int]:
    """Row-major cell colours of the data area: 1 = black."""
    cells = []
    for i in range(GRID * GRID):
        bit = (frame[i // 8] >> (7 - i % 8)) & 1 if i < len(frame) * 8 else 0
        cells.append(bit ^ MASK[i])
    return cells


def cells_to_frame(cells) -> bytes:
    frame = bytearray(FRAME_BYTES)
    for i in range(FRAME_BYTES * 8):
        if int(cells[i]) ^ MASK[i]:
            frame[i // 8] |= 0x80 >> (i % 8)
    return bytes(frame)


class Assembler:
    """Collects frames in any order until the message is whole."""

    def __init__(self):
        self.reset()

    def reset(self):
        self.message_id: Optional[int] = None
        self.total = 0
        self.chunks = {}
        self.data: Optional[bytes] = None

    @property
    def received(self) -> int:
        return len(self.chunks)

    @property
    def complete(self) -> bool:
        return self.data is not None

    def missing(self) -> List[int]:
        return [i for i in range(self.total) if i not in self.chunks]

    def add(self, frame: bytes) -> bool:
        """Returns True when the frame contributed a new chunk."""
        if self.complete or not is_valid_frame(frame):
            return False

        message_id, index, total, length = frame[:4]
        chunk = frame[4:4 + length]
        if (message_id, total) != (self.message_id, self.total) or \
                self.chunks.get(index, chunk) != chunk:
            self.reset()  # the sender switched to a different message
            self.message_id, self.total = message_id, total
        if index in self.chunks:
            return False

        self.chunks[index] = chunk
        if len(self.chunks) == self.total:
            data = b"".join(self.chunks[i] for i in range(self.total))
            if zlib.crc32(data) & 0xFF == self.message_id:
                self.data = data
            else:
                self.reset()
        return True
