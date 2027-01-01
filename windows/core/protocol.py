"""
Transferer protocol v4 - shared with the Android app (FrameCodec.kt).

A message (text or a file) is cut into K equal blocks and sent as an endless
stream of QR codes using a fountain code:

  - frames 0 .. K-1 carry the blocks themselves;
  - every later frame carries the XOR of a pseudo-random half of the blocks.

Any K frames, plus usually one or two more, rebuild the message, whichever
frames they are. So the receiver may start at any time, and a missed frame only
costs the time it took to show.

Content of each QR code (numbers are big-endian):

    [0xF4] [MESSAGE CRC32: 4] [MESSAGE LENGTH: 4] [SEQUENCE: 4] [BLOCK] [FRAME CRC32: 4]

The message is [0] [body] or [1] [zlib-compressed body], and the body is
[0] [utf-8 text] or [1] [NAME LENGTH] [NAME] [file bytes].
"""

import unicodedata
import zlib
from typing import NamedTuple, Optional

MAGIC = 0xF4
_HEADER = 13
OVERHEAD = _HEADER + 4

# Bytes per QR code, chosen to fit QR versions 10, 20 and 25 at error level L.
FRAME_SMALL = 250    # easiest to read
FRAME_MEDIUM = 850
FRAME_LARGE = 1260   # fastest

MAX_CONTENT_BYTES = 1024 * 1024
_MAX_BODY = MAX_CONTENT_BYTES + 2 + 255
MAX_MESSAGE_BYTES = 1 + _MAX_BODY
MAX_BLOCKS = 5000    # bounds the receiver's work for a forged header

_WORD = (1 << 64) - 1


class Content(NamedTuple):
    name: Optional[str]  # None for a text message
    data: bytes


class Frame(NamedTuple):
    crc: int        # of the whole message
    length: int     # of the whole message
    sequence: int
    block: bytes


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


def _compress(body: bytes) -> bytes:
    packed = zlib.compress(body)
    return b"\x01" + packed if len(packed) < len(body) else b"\x00" + body


def pack_text(text: str) -> bytes:
    data = text.encode("utf-8")
    if len(data) > MAX_CONTENT_BYTES:
        raise ValueError(f"Text is longer than {MAX_CONTENT_BYTES:,} bytes")
    return _compress(b"\x00" + data)


def pack_file(name: str, data: bytes) -> bytes:
    if len(data) > MAX_CONTENT_BYTES:
        raise ValueError(f"File is {len(data):,} bytes; the limit is {MAX_CONTENT_BYTES:,}")
    encoded = safe_name(name).encode("utf-8")
    return _compress(bytes([1, len(encoded)]) + encoded + data)


def unpack(message: bytes) -> Content:
    """Raises ValueError for a damaged or oversized message."""
    body = message[1:]
    if message[:1] == b"\x01":
        inflater = zlib.decompressobj()
        try:
            body = inflater.decompress(body, _MAX_BODY + 1)
        except zlib.error as error:
            raise ValueError(f"Damaged data: {error}") from None
        if len(body) > _MAX_BODY or not inflater.eof:
            raise ValueError("Damaged or oversized data")
    if body[:1] == b"\x01" and len(body) >= 2 and len(body) >= 2 + body[1]:
        end = 2 + body[1]
        return Content(safe_name(body[2:end].decode("utf-8", errors="replace")), body[end:])
    return Content(None, body[1:])


def block_mask(crc: int, sequence: int, total: int) -> int:
    """Which blocks a frame XORs together: bit i set means block i."""
    if sequence < total:
        return 1 << sequence
    state = (crc << 32) | sequence
    mask = 0
    for word in range((total + 63) // 64):  # splitmix64
        state = (state + 0x9E3779B97F4A7C15) & _WORD
        z = ((state ^ (state >> 30)) * 0xBF58476D1CE4E5B9) & _WORD
        z = ((z ^ (z >> 27)) * 0x94D049BB133111EB) & _WORD
        mask |= (z ^ (z >> 31)) << (64 * word)
    mask &= (1 << total) - 1
    return mask or 1 << (sequence % total)


def parse_frame(frame: bytes) -> Optional[Frame]:
    """The parts of a Transferer frame, or None for anything else."""
    size = len(frame) - OVERHEAD
    if size < 1 or frame[0] != MAGIC:
        return None
    if zlib.crc32(frame[:-4]) != int.from_bytes(frame[-4:], "big"):
        return None
    length = int.from_bytes(frame[5:9], "big")
    if not 1 <= length <= MAX_MESSAGE_BYTES or (length + size - 1) // size > MAX_BLOCKS:
        return None
    return Frame(int.from_bytes(frame[1:5], "big"), length,
                 int.from_bytes(frame[9:13], "big"), bytes(frame[_HEADER:-4]))


class Encoder:
    """Makes any frame of one message on demand."""

    def __init__(self, message: bytes, frame_size: int = FRAME_MEDIUM):
        if not 1 <= len(message) <= MAX_MESSAGE_BYTES:
            raise ValueError("Nothing to send" if not message else "Too large to send")
        # A message that fits one code gets a code no bigger than it needs.
        self.block_size = min(frame_size - OVERHEAD, len(message))
        self.total = (len(message) + self.block_size - 1) // self.block_size
        if self.total > MAX_BLOCKS:
            raise ValueError("Too large for this code size; pick a bigger one")
        self.length = len(message)
        self.crc = zlib.crc32(message)
        size = self.block_size
        self._blocks = [int.from_bytes(message[i * size:(i + 1) * size].ljust(size, b"\0"), "big")
                        for i in range(self.total)]

    def frame(self, sequence: int) -> bytes:
        mask = block_mask(self.crc, sequence, self.total)
        value = 0
        while mask:
            low = mask & -mask
            value ^= self._blocks[low.bit_length() - 1]
            mask ^= low
        body = (bytes([MAGIC]) + self.crc.to_bytes(4, "big") + self.length.to_bytes(4, "big")
                + (sequence & 0xFFFFFFFF).to_bytes(4, "big") + value.to_bytes(self.block_size, "big"))
        return body + zlib.crc32(body).to_bytes(4, "big")


class Assembler:
    """Collects frames until they determine the message (Gaussian elimination)."""

    def __init__(self):
        self.reset()

    def reset(self):
        self._key = None
        self._rows = {}          # lowest set bit of a mask -> (mask, value)
        self.total = 0           # blocks needed
        self.block_size = 0
        self.data: Optional[bytes] = None  # the finished message

    @property
    def received(self) -> int:
        """Independent blocks collected so far."""
        return len(self._rows)

    @property
    def complete(self) -> bool:
        return self.data is not None

    def add(self, frame: bytes) -> bool:
        """Returns True when the frame told us something new."""
        if self.complete:
            return False
        parsed = parse_frame(frame)
        if parsed is None:
            return False

        key = (parsed.crc, parsed.length, len(parsed.block))
        if key != self._key:
            self.reset()  # the sender switched to a different message
            self._key = key
            self.block_size = len(parsed.block)
            self.total = (parsed.length + self.block_size - 1) // self.block_size

        mask = block_mask(parsed.crc, parsed.sequence, self.total)
        value = int.from_bytes(parsed.block, "big")
        while mask:
            pivot = (mask & -mask).bit_length() - 1
            row = self._rows.get(pivot)
            if row is None:
                self._rows[pivot] = (mask, value)
                if len(self._rows) == self.total:
                    self._solve()
                return True
            mask ^= row[0]
            value ^= row[1]
        return False

    def _solve(self):
        values = [0] * self.total
        for pivot in range(self.total - 1, -1, -1):
            mask, value = self._rows[pivot]
            mask &= mask - 1  # the rest are higher blocks, already solved
            while mask:
                low = mask & -mask
                value ^= values[low.bit_length() - 1]
                mask ^= low
            values[pivot] = value
        crc, length, size = self._key
        data = b"".join(v.to_bytes(size, "big") for v in values)[:length]
        if zlib.crc32(data) == crc:
            self.data = data
        else:
            self.reset()
