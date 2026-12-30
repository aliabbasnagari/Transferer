"""
Transferer protocol v3 - shared with the Android app (FrameCodec.kt).

A message (text or a file) is split into numbered chunks. Every picture shown on
screen is one self-contained frame:

    [ID: 2] [INDEX: 2] [TOTAL: 2] [LENGTH: 1] [PAYLOAD] [CRC32: 4]

The sender loops over the frames, so the receiver may start at any time, miss
frames and see them in any order. ID is the low 16 bits of the CRC32 of the whole
message and is checked again once all chunks have arrived.

The message itself is [0] [utf-8 text] or [1] [NAME LENGTH] [NAME] [file bytes].
"""

import unicodedata
import zlib
from typing import List, NamedTuple, Optional

STANDARD = 14        # data cells per side: most tolerant
DENSE = 30           # about 8x the payload, for files
GRIDS = (STANDARD, DENSE)

_HEADER = 7
_OVERHEAD = _HEADER + 4
_MAX_CHUNKS = 0xFFFF
MAX_CONTENT_BYTES = 1024 * 1024


def frame_bytes(grid: int) -> int:
    return grid * grid // 8


def payload_size(grid: int) -> int:
    return frame_bytes(grid) - _OVERHEAD


def grid_of(frame: bytes) -> int:
    for grid in GRIDS:
        if len(frame) == frame_bytes(grid):
            return grid
    raise ValueError(f"Not a frame: {len(frame)} bytes")


def _build_mask() -> List[int]:
    """Fixed LFSR pattern that keeps frames from being mostly one colour."""
    state, mask = 0xACE1, []
    for _ in range(DENSE * DENSE):
        bit = state & 1
        state >>= 1
        if bit:
            state ^= 0xB400
        mask.append(bit)
    return mask


MASK = _build_mask()


class Content(NamedTuple):
    name: Optional[str]  # None for a text message
    data: bytes


def safe_name(name: str) -> str:
    """A received file name is untrusted: keep only a harmless base name."""
    name = name.replace("\\", "/").rsplit("/", 1)[-1]
    name = "".join(c for c in name
                   if c not in '<>:"|?*' and unicodedata.category(c)[0] != "C")
    name = name.strip(". ")
    reserved = {"CON", "PRN", "AUX", "NUL"} | {f"{p}{i}" for p in ("COM", "LPT") for i in range(1, 10)}
    if name.split(".")[0].upper().strip() in reserved:
        name = "_" + name
    stem, dot, extension = name.rpartition(".")
    if not dot or len(extension.encode()) > 20:
        stem, extension = name, ""
    suffix = "." + extension if extension else ""
    while len((stem + suffix).encode()) > 200:
        stem = stem[:-1]
    return (stem + suffix) or "received.bin"


def pack_text(text: str) -> bytes:
    return b"\x00" + text.encode("utf-8")


def pack_file(name: str, data: bytes) -> bytes:
    if len(data) > MAX_CONTENT_BYTES:
        raise ValueError(f"File is {len(data):,} bytes; the limit is {MAX_CONTENT_BYTES:,}")
    encoded = safe_name(name).encode("utf-8")
    return bytes([1, len(encoded)]) + encoded + data


def unpack(message: bytes) -> Content:
    if message[:1] == b"\x01" and len(message) >= 2 and len(message) >= 2 + message[1]:
        end = 2 + message[1]
        return Content(safe_name(message[2:end].decode("utf-8", errors="replace")), message[end:])
    return Content(None, message[1:])


def encode_frames(message: bytes, grid: int = STANDARD) -> List[bytes]:
    size = payload_size(grid)
    if len(message) < 2:
        raise ValueError("Nothing to send")
    total = (len(message) + size - 1) // size
    if total > _MAX_CHUNKS or len(message) > MAX_CONTENT_BYTES + 257:
        raise ValueError("Too large to send; try the dense grid or a smaller file")

    message_id = zlib.crc32(message) & 0xFFFF
    frames = []
    for index in range(total):
        chunk = message[index * size:(index + 1) * size]
        body = (message_id.to_bytes(2, "big") + index.to_bytes(2, "big")
                + total.to_bytes(2, "big") + bytes([len(chunk)]) + chunk.ljust(size, b"\0"))
        frames.append(body + zlib.crc32(body).to_bytes(4, "big"))
    return frames


def is_valid_frame(frame: bytes) -> bool:
    if len(frame) not in (frame_bytes(g) for g in GRIDS):
        return False
    index = int.from_bytes(frame[2:4], "big")
    total = int.from_bytes(frame[4:6], "big")
    if index >= total or not 1 <= frame[6] <= len(frame) - _OVERHEAD:
        return False
    return zlib.crc32(frame[:-4]) == int.from_bytes(frame[-4:], "big")


class Assembler:
    """Collects frames in any order until the message is whole."""

    def __init__(self):
        self.reset()

    def reset(self):
        self.key = None
        self.total = 0
        self.chunks = {}
        self.data: Optional[bytes] = None  # the finished message

    @property
    def received(self) -> int:
        return len(self.chunks)

    @property
    def complete(self) -> bool:
        return self.data is not None

    def add(self, frame: bytes) -> bool:
        """Returns True when the frame contributed a new chunk."""
        if self.complete or not is_valid_frame(frame):
            return False

        message_id = int.from_bytes(frame[0:2], "big")
        index = int.from_bytes(frame[2:4], "big")
        total = int.from_bytes(frame[4:6], "big")
        chunk = frame[_HEADER:_HEADER + frame[6]]
        key = (message_id, total, len(frame))
        if key != self.key or self.chunks.get(index, chunk) != chunk:
            self.reset()  # the sender switched to a different message
            self.key, self.total = key, total
        if index in self.chunks:
            return False

        self.chunks[index] = chunk
        if len(self.chunks) == total:
            data = b"".join(self.chunks[i] for i in range(total))
            if zlib.crc32(data) & 0xFFFF == message_id:
                self.data = data
            else:
                self.reset()
        return True
