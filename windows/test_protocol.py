"""Protocol and vision tests. Run: python test_protocol.py"""

import random
import unittest

import cv2
import numpy as np

from core import vision
from core.protocol import Assembler, encode_frames, MAX_MESSAGE_BYTES

# Same vector as FrameCodecTest.kt: keeps the Python and Android formats identical.
VECTOR_MESSAGE = b"Transferer v2"
VECTOR_FRAME = encode_frames(VECTOR_MESSAGE)[0].hex()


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
        message = bytes(range(256)) * 3
        frames = encode_frames(message) * 2
        random.Random(1).shuffle(frames)
        assembler = Assembler()
        for frame in frames:
            assembler.add(frame)
        self.assertEqual(assembler.data, message)

    def test_corrupt_frame_is_rejected(self):
        frame = bytearray(encode_frames(b"hello")[0])
        frame[6] ^= 1
        self.assertFalse(Assembler().add(bytes(frame)))

    def test_new_message_replaces_partial_one(self):
        assembler = Assembler()
        assembler.add(encode_frames(b"a" * 40)[0])
        for frame in encode_frames(b"second"):
            assembler.add(frame)
        self.assertEqual(assembler.data, b"second")

    def test_size_limits(self):
        self.assertEqual(len(encode_frames(b"x" * MAX_MESSAGE_BYTES)), 255)
        with self.assertRaises(ValueError):
            encode_frames(b"x" * (MAX_MESSAGE_BYTES + 1))


class VisionTest(unittest.TestCase):
    def test_reads_tilted_rotated_and_mirrored_frames_among_clutter(self):
        rng = random.Random(7)
        attempts, read = 120, 0
        for i in range(attempts):
            frame = encode_frames(bytes(rng.getrandbits(8) for _ in range(16)))[0]
            image = photograph(vision.render(frame), rng, mirror=i % 4 == 0)
            found = vision.decode(image)
            if found and found.frame is not None:
                self.assertEqual(found.frame, frame, "accepted a wrong frame")
                read += 1
        print(f"\n  read {read}/{attempts} degraded pictures")
        self.assertGreaterEqual(read, attempts * 0.95)

    def test_no_data_from_noise_or_clutter(self):
        rng = random.Random(3)
        for _ in range(40):
            image = photograph(np.full((360, 360), 255, np.uint8), rng)
            found = vision.decode(image)
            self.assertTrue(found is None or found.frame is None)


if __name__ == "__main__":
    unittest.main()
