"""Protocol and vision tests. Run: python test_protocol.py"""

import random
import unittest

import cv2
import numpy as np

from core import vision
from core.protocol import (
    Assembler, DENSE, GRIDS, MAX_CONTENT_BYTES, STANDARD,
    encode_frames, pack_file, pack_text, payload_size, safe_name, unpack,
)

# Same vector as FrameCodecTest.kt: keeps the Python and Android formats identical.


def photograph(picture, rng, angle=None, mirror=False):
    """Puts a rendered frame into a cluttered, tilted, blurred, noisy camera image."""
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


class ProtocolTest(unittest.TestCase):
    def test_frames_reassemble_out_of_order_with_duplicates(self):
        for grid in GRIDS:
            message = pack_file("a.bin", bytes(range(256)) * 40)
            frames = encode_frames(message, grid) * 2
            random.Random(1).shuffle(frames)
            assembler = Assembler()
            for frame in frames:
                assembler.add(frame)
            self.assertEqual(assembler.data, message)

    def test_corrupt_frame_is_rejected(self):
        frame = bytearray(encode_frames(pack_text("hello"))[0])
        frame[8] ^= 1
        self.assertFalse(Assembler().add(bytes(frame)))

    def test_new_message_replaces_partial_one(self):
        assembler = Assembler()
        assembler.add(encode_frames(pack_text("a" * 40))[0])
        for frame in encode_frames(pack_text("second")):
            assembler.add(frame)
        self.assertEqual(unpack(assembler.data), (None, b"second"))

    def test_file_round_trip_and_limits(self):
        content = unpack(pack_file("r\u00e9sum\u00e9.pdf", b"\x00\xff"))
        self.assertEqual(content, ("r\u00e9sum\u00e9.pdf", b"\x00\xff"))
        self.assertEqual(unpack(pack_file("empty.txt", b"")), ("empty.txt", b""))
        with self.assertRaises(ValueError):
            pack_file("big", bytes(MAX_CONTENT_BYTES + 1))
        encode_frames(pack_file("big", bytes(MAX_CONTENT_BYTES)), DENSE)

    def test_hostile_file_names_are_neutralised(self):
        self.assertEqual(safe_name("..\\..\\Windows\\evil.exe"), "evil.exe")
        self.assertEqual(safe_name("/etc/passwd"), "passwd")
        self.assertEqual(safe_name("con.txt"), "_con.txt")
        self.assertEqual(safe_name("a\u202egpj.exe"), "agpj.exe")
        self.assertEqual(safe_name(".."), "received.bin")
        self.assertLessEqual(len(safe_name("x" * 500 + ".zip").encode()), 200)


class VisionTest(unittest.TestCase):
    def read_degraded(self, grid, attempts):
        rng = random.Random(7)
        read = 0
        for i in range(attempts):
            data = bytes(rng.getrandbits(8) for _ in range(payload_size(grid)))
            frame = encode_frames(data, grid)[0]
            image = photograph(vision.render(frame, cell=600 // (grid + 4)), rng, mirror=i % 4 == 0)
            found = vision.decode(image)
            if found and found.frame is not None:
                self.assertEqual(found.frame, frame, "accepted a wrong frame")
                read += 1
        print(f"\n  {grid}x{grid}: read {read}/{attempts} degraded pictures")
        return read / attempts

    def test_reads_standard_grid(self):
        self.assertGreaterEqual(self.read_degraded(STANDARD, 120), 0.95)

    def test_reads_dense_grid(self):
        self.assertGreaterEqual(self.read_degraded(DENSE, 120), 0.90)

    def test_no_data_from_noise_or_clutter(self):
        rng = random.Random(3)
        for _ in range(40):
            image = photograph(np.full((360, 360), 255, np.uint8), rng)
            found = vision.decode(image)
            self.assertTrue(found is None or found.frame is None)


if __name__ == "__main__":
    unittest.main()
