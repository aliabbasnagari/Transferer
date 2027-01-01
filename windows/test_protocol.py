"""Protocol and QR tests. Run: python test_protocol.py"""

import hashlib
import random
import unittest
import zlib

import cv2
import numpy as np

from core import vision
from core.protocol import (
    Assembler, Encoder, FRAME_LARGE, FRAME_MEDIUM, FRAME_SMALL, MAX_CONTENT_BYTES,
    block_mask, pack_file, pack_text, parse_frame, safe_name, unpack,
)


def photograph(picture, rng, angle=None, mirror=False):
    """Puts a rendered code into a cluttered, tilted, blurred, noisy camera image."""
    width, height = 1280, 720
    scene = np.full((height, width), rng.randint(40, 200), np.uint8)
    for _ in range(25):  # clutter, including big bright shapes
        x, y = rng.randint(0, width), rng.randint(0, height)
        cv2.rectangle(scene, (x, y), (x + rng.randint(20, 400), y + rng.randint(20, 300)),
                      rng.randint(0, 255), -1)

    side = picture.shape[0]
    half = rng.uniform(170, 300)
    theta = np.radians(rng.uniform(0, 360) if angle is None else angle)
    cx, cy = rng.uniform(half * 1.3, width - half * 1.3), height / 2
    corners = []
    for dx, dy in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
        x = dx * half * np.cos(theta) - dy * half * np.sin(theta)
        y = dx * half * np.sin(theta) + dy * half * np.cos(theta)
        corners.append([cx + x + rng.uniform(-.1, .1) * half, cy + y + rng.uniform(-.1, .1) * half])

    source = np.float32([[0, 0], [side, 0], [side, side], [0, side]])
    matrix = cv2.getPerspectiveTransform(source, np.float32(corners))
    dim = rng.uniform(0.55, 1.0)
    shown = (picture * dim + 20).clip(0, 255).astype(np.uint8)
    warped = cv2.warpPerspective(shown, matrix, (width, height))
    covered = cv2.warpPerspective(np.full_like(picture, 255), matrix, (width, height))
    scene = np.where(covered > 127, warped, scene)

    scene = cv2.GaussianBlur(scene, (5, 5), 1.2)
    gradient = np.linspace(rng.uniform(0.7, 1), rng.uniform(1, 1.2), width)
    noise = np.random.default_rng(rng.randint(0, 2**31)).normal(0, 6, scene.shape)
    scene = (scene * gradient + noise).clip(0, 255).astype(np.uint8)
    return cv2.flip(scene, 1) if mirror else scene


def random_file(size, seed=5):
    return pack_file("a.bin", random.Random(seed).randbytes(size))


def transfer(encoder, sequences, assembler=None):
    """Feeds frames until complete; returns (assembler, number of frames used)."""
    assembler = assembler or Assembler()
    used = 0
    for sequence in sequences:
        assembler.add(encoder.frame(sequence))
        used += 1
        if assembler.complete:
            break
    return assembler, used


class ProtocolTest(unittest.TestCase):
    def test_without_losses_exactly_the_blocks_are_needed(self):
        message = random_file(20_000)
        encoder = Encoder(message)
        assembler, used = transfer(encoder, range(10_000))
        self.assertEqual(assembler.data, message)
        self.assertEqual(used, encoder.total)

    def test_losses_and_late_start_cost_only_the_frames_lost(self):
        message = random_file(60_000)
        encoder = Encoder(message)
        rng = random.Random(1)
        extra = []
        for trial in range(20):
            start = rng.randrange(0, 2 * encoder.total)
            heard = [s for s in range(start, start + 20 * encoder.total) if rng.random() > 0.4]
            assembler, used = transfer(encoder, heard)
            self.assertEqual(assembler.data, message)
            extra.append(used - encoder.total)
        self.assertLessEqual(max(extra), 12, extra)  # frames heard beyond the minimum

    def test_frames_in_any_order_with_duplicates(self):
        message = random_file(5_000)
        encoder = Encoder(message, FRAME_SMALL)
        sequences = list(range(encoder.total)) * 2
        random.Random(2).shuffle(sequences)
        self.assertEqual(transfer(encoder, sequences)[0].data, message)

    def test_largest_file(self):
        message = pack_file("big", random.Random(3).randbytes(MAX_CONTENT_BYTES))
        encoder = Encoder(message)
        assembler, _ = transfer(encoder, range(encoder.total // 2, 3 * encoder.total))
        self.assertEqual(assembler.data, message)
        with self.assertRaises(ValueError):
            pack_file("big", bytes(MAX_CONTENT_BYTES + 1))

    def test_corrupt_and_foreign_frames_are_rejected(self):
        frame = bytearray(Encoder(pack_text("hello")).frame(0))
        frame[14] ^= 1
        self.assertFalse(Assembler().add(bytes(frame)))
        self.assertIsNone(parse_frame(b"https://example.com/some-other-qr-code"))

    def test_forged_header_cannot_demand_huge_work(self):
        body = bytes([0xF4]) + bytes(4) + (1 << 31).to_bytes(4, "big") + bytes(4) + b"x"
        self.assertIsNone(parse_frame(body + zlib.crc32(body).to_bytes(4, "big")))

    def test_new_message_replaces_partial_one(self):
        assembler = Assembler()
        assembler.add(Encoder(random_file(3_000)).frame(0))
        second = pack_text("second")
        assembler.add(Encoder(second).frame(0))
        self.assertEqual(unpack(assembler.data), (None, b"second"))

    def test_compression_and_round_trips(self):
        text = "the same line again\n" * 500
        self.assertLess(len(pack_text(text)), 200)
        self.assertEqual(unpack(pack_text(text)), (None, text.encode()))
        content = unpack(pack_file("r\u00e9sum\u00e9.pdf", b"\x00\xff"))
        self.assertEqual(content, ("r\u00e9sum\u00e9.pdf", b"\x00\xff"))
        self.assertEqual(unpack(pack_file("empty.txt", b"")), ("empty.txt", b""))

    def test_decompression_bomb_is_refused(self):
        with self.assertRaises(ValueError):
            unpack(b"\x01" + zlib.compress(bytes(20 * MAX_CONTENT_BYTES)))
        with self.assertRaises(ValueError):
            unpack(b"\x01not zlib")

    def test_hostile_file_names_are_neutralised(self):
        self.assertEqual(safe_name("..\\..\\Windows\\evil.exe"), "evil.exe")
        self.assertEqual(safe_name("/etc/passwd"), "passwd")
        self.assertEqual(safe_name("con.txt"), "_con.txt")
        self.assertEqual(safe_name("a\u202egpj.exe"), "agpj.exe")
        self.assertEqual(safe_name(".."), "received.bin")
        self.assertLessEqual(len(safe_name("x" * 500 + ".zip").encode()), 200)

    def test_vectors_shared_with_android(self):
        """The same values are asserted in TransferPipelineTest.kt."""
        message = b"\x00\x00" + bytes(range(200))
        encoder = Encoder(message, 40)
        self.assertEqual(encoder.total, 9)
        self.assertEqual(encoder.frame(2).hex(), "f4c4c8e7d2000000ca000000022c2d2e2f303132333435363738393a3b3c3d3e3f404142e96e53a6")
        self.assertEqual(encoder.frame(20).hex(), "f4c4c8e7d2000000ca000000142c2c242d363708011a1b6c555e5f50a9a2a37c740c0c14c849e0a7")
        digest = hashlib.sha256(b"".join(encoder.frame(s) for s in range(40))).hexdigest()
        self.assertEqual(digest, VECTOR_DIGEST)
        self.assertEqual(block_mask(0xDEADBEEF, 1000, 200), VECTOR_MASK)


VECTOR_DIGEST = "04d77a6a01f12f8df58a5231df95b910f73428ebe13c47ffb83b0d9da8fd752a"
VECTOR_MASK = 0x2d36fa7b8d15c7b6ca160d70c60beaf1364f7d3d1ded7c2712


class QrTest(unittest.TestCase):
    def read_degraded(self, frame_size, attempts=60):
        rng = random.Random(7)
        encoder = Encoder(random_file(20_000), frame_size)
        read = 0
        for i in range(attempts):
            frame = encoder.frame(i)
            picture = vision.render(frame)
            scale = 600 // picture.shape[0]
            picture = np.repeat(np.repeat(picture, scale, 0), scale, 1)
            found = vision.decode(photograph(picture, rng, mirror=i % 4 == 0))
            if found and found.frame is not None:
                self.assertEqual(found.frame, frame, "read a wrong frame")
                read += 1
        print(f"\n  {frame_size} byte codes: read {read}/{attempts} degraded pictures")
        return read / attempts

    def test_reads_small_codes(self):
        self.assertGreaterEqual(self.read_degraded(FRAME_SMALL), 0.90)

    def test_reads_medium_codes(self):
        self.assertGreaterEqual(self.read_degraded(FRAME_MEDIUM), 0.80)

    def test_reads_large_codes(self):
        self.assertGreaterEqual(self.read_degraded(FRAME_LARGE), 0.70)

    def test_code_sizes(self):
        for frame_size, modules in ((FRAME_SMALL, 57), (FRAME_MEDIUM, 97), (FRAME_LARGE, 117)):
            picture = vision.render(Encoder(random_file(20_000), frame_size).frame(0))
            self.assertEqual(picture.shape[0], modules + 2 * vision.QUIET_ZONE)

    def test_no_data_from_clutter(self):
        rng = random.Random(3)
        for _ in range(40):
            found = vision.decode(photograph(np.full((360, 360), 255, np.uint8), rng))
            self.assertTrue(found is None or found.frame is None)


if __name__ == "__main__":
    unittest.main()
