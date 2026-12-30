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

from .protocol import GRID, TOTAL, frame_to_cells, cells_to_frame, is_valid_frame

_CELL = 10  # pixels per cell in the corrected image
_MAX_CANDIDATES = 8


@dataclass
class Detection:
    corners: np.ndarray          # 4 x 2, in image pixels
    frame: Optional[bytes]       # None when the outline was found but not readable


def render(frame: Optional[bytes], cell: int = 20) -> np.ndarray:
    """Grayscale picture of a frame, including a one-cell white quiet zone."""
    side = TOTAL + 2
    cells = np.full((side, side), 255, np.uint8)
    cells[1:-1, 1:-1] = 0
    data = np.full((GRID, GRID), 255, np.uint8)
    if frame is not None:
        data[np.array(frame_to_cells(frame)).reshape(GRID, GRID) == 1] = 0
    else:
        data[np.indices((GRID, GRID)).sum(axis=0) % 2 == 0] = 0
    cells[2:-2, 2:-2] = data
    return np.repeat(np.repeat(cells, cell, axis=0), cell, axis=1)


def _candidates(gray: np.ndarray) -> List[np.ndarray]:
    block = (min(gray.shape) // 4) | 1
    masks = (
        cv2.adaptiveThreshold(gray, 255, cv2.ADAPTIVE_THRESH_MEAN_C,
                              cv2.THRESH_BINARY_INV, block, 10),
        cv2.threshold(gray, 0, 255, cv2.THRESH_BINARY_INV + cv2.THRESH_OTSU)[1],
    )
    min_area = (TOTAL * 3) ** 2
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


def _read(gray: np.ndarray, quad: np.ndarray):
    """(looks like a grid, frame bytes or None) for one candidate outline."""
    size = TOTAL * _CELL
    target = np.float32([[0, 0], [size, 0], [size, size], [0, size]])
    matrix = cv2.getPerspectiveTransform(quad, target)
    flat = cv2.warpPerspective(gray, matrix, (size, size))

    # Average the middle of every cell.
    core = flat.reshape(TOTAL, _CELL, TOTAL, _CELL)[:, 3:7, :, 3:7]
    values = core.mean(axis=(1, 3))

    level, _ = cv2.threshold(np.clip(values, 0, 255).astype(np.uint8), 0, 255,
                             cv2.THRESH_BINARY + cv2.THRESH_OTSU)
    ring = np.ones((TOTAL, TOTAL), bool)
    ring[1:-1, 1:-1] = False
    if (values[ring] <= level).mean() < 0.85:
        return False, None

    data = values[1:-1, 1:-1]
    for threshold in (level, (np.median(values[ring]) + np.percentile(data, 90)) / 2):
        black = (data <= threshold).astype(np.uint8)
        for turns in range(4):
            turned = np.rot90(black, turns)
            for matrix_view in (turned, turned.T):
                frame = cells_to_frame(matrix_view.ravel())
                if is_valid_frame(frame):
                    return True, frame
    return True, None


def decode(gray: np.ndarray) -> Optional[Detection]:
    """Best detection in a grayscale image, or None when no grid is visible."""
    unreadable = None
    for quad in _candidates(gray):
        is_grid, frame = _read(gray, quad)
        if frame is not None:
            return Detection(quad, frame)
        if is_grid and unreadable is None:
            unreadable = Detection(quad, None)
    return unreadable
