"""
Finds the bit grid in a camera image and reads it.

The grid is a square with a solid black border on a white background. Every dark
four-sided outline is a candidate; it is perspective-corrected and sampled, and
only a frame whose CRC matches is accepted. That makes rotation, tilt and
mirroring irrelevant and keeps background clutter from producing data.
"""

from dataclasses import dataclass
from typing import List, Optional

import cv2
import numpy as np

from .protocol import GRIDS, MASK, STANDARD, frame_bytes, grid_of, is_valid_frame

_CELL = 10  # pixels per cell in the corrected image
_MAX_CANDIDATES = 8
_MASK = np.array(MASK, np.uint8)


@dataclass
class Detection:
    corners: np.ndarray          # 4 x 2, in image pixels
    frame: Optional[bytes]       # None when the outline was found but not readable


def render(frame: Optional[bytes], cell: int = 20, grid: int = STANDARD) -> np.ndarray:
    """Grayscale picture of a frame, including a one-cell white quiet zone."""
    if frame is not None:
        grid = grid_of(frame)
        bits = np.zeros(grid * grid, np.uint8)
        payload = np.unpackbits(np.frombuffer(frame, np.uint8))
        bits[:payload.size] = payload
        black = (bits ^ _MASK[:grid * grid]).reshape(grid, grid) == 1
    else:
        black = np.indices((grid, grid)).sum(axis=0) % 2 == 0

    side = grid + 4  # quiet zone and border on both sides
    cells = np.full((side, side), 255, np.uint8)
    cells[1:-1, 1:-1] = 0
    cells[2:-2, 2:-2] = np.where(black, 0, 255)
    return np.repeat(np.repeat(cells, cell, axis=0), cell, axis=1)


def _candidates(gray: np.ndarray) -> List[np.ndarray]:
    block = (min(gray.shape) // 4) | 1
    masks = (
        cv2.adaptiveThreshold(gray, 255, cv2.ADAPTIVE_THRESH_MEAN_C,
                              cv2.THRESH_BINARY_INV, block, 10),
        cv2.threshold(gray, 0, 255, cv2.THRESH_BINARY_INV + cv2.THRESH_OTSU)[1],
    )
    min_area = ((STANDARD + 2) * 3) ** 2
    quads = []
    for mask in masks:
        contours, _ = cv2.findContours(mask, cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)
        for contour in contours:
            if cv2.contourArea(contour) < min_area:
                continue
            quad = cv2.approxPolyDP(contour, 0.03 * cv2.arcLength(contour, True), True)
            if len(quad) != 4 or not cv2.isContourConvex(quad):
                continue
            quads.append(quad.reshape(4, 2).astype(np.float32))
    quads.sort(key=cv2.contourArea, reverse=True)
    return quads[:_MAX_CANDIDATES * len(masks)]


def _read(gray: np.ndarray, quad: np.ndarray, grid: int):
    """(looks like a grid, frame bytes or None) for one candidate outline."""
    total = grid + 2
    size = total * _CELL
    target = np.float32([[0, 0], [size, 0], [size, size], [0, size]])
    matrix = cv2.getPerspectiveTransform(quad, target)
    flat = cv2.warpPerspective(gray, matrix, (size, size))

    # Average the middle of every cell.
    core = flat.reshape(total, _CELL, total, _CELL)[:, 3:7, :, 3:7]
    values = core.mean(axis=(1, 3))

    level, _ = cv2.threshold(np.clip(values, 0, 255).astype(np.uint8), 0, 255,
                             cv2.THRESH_BINARY + cv2.THRESH_OTSU)
    ring = np.ones((total, total), bool)
    ring[1:-1, 1:-1] = False
    if (values[ring] <= level).mean() < 0.85:
        return False, None

    data = values[1:-1, 1:-1]
    length = frame_bytes(grid)
    mask = _MASK[:grid * grid]
    for threshold in (level, (np.median(values[ring]) + np.percentile(data, 90)) / 2):
        black = (data <= threshold).astype(np.uint8)
        for turns in range(4):
            turned = np.rot90(black, turns)
            for view in (turned, turned.T):
                frame = np.packbits((view.ravel() ^ mask)[:length * 8]).tobytes()
                if is_valid_frame(frame):
                    return True, frame
    return True, None


def decode(gray: np.ndarray) -> Optional[Detection]:
    """Best detection in a grayscale image, or None when no grid is visible."""
    unreadable = None
    for quad in _candidates(gray):
        for grid in GRIDS:
            is_grid, frame = _read(gray, quad, grid)
            if frame is not None:
                return Detection(quad, frame)
            if is_grid and unreadable is None:
                unreadable = Detection(quad, None)
    return unreadable
