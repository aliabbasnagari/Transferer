"""
Draws and reads the QR codes that carry the protocol frames (zxing-cpp).
"""

from dataclasses import dataclass
from typing import Optional

import numpy as np
import zxingcpp

from .protocol import parse_frame

QUIET_ZONE = 4  # white modules around the code


@dataclass
class Detection:
    corners: np.ndarray          # 4 x 2, in image pixels
    frame: Optional[bytes]       # None when a code was seen but not readable


def render(frame: bytes) -> np.ndarray:
    """Grayscale picture of a frame at one pixel per module, quiet zone included."""
    code = zxingcpp.create_barcode(frame, zxingcpp.BarcodeFormat.QRCode, ec_level="L")
    modules = np.array(zxingcpp.write_barcode_to_image(code, scale=1, add_quiet_zones=False))
    return np.pad(modules, QUIET_ZONE, constant_values=255)


def decode(gray: np.ndarray) -> Optional[Detection]:
    """The Transferer frame in a grayscale image, or None when no code is visible."""
    results = zxingcpp.read_barcodes(gray, formats=zxingcpp.BarcodeFormat.QRCode,
                                     try_invert=False, return_errors=True)
    unreadable = None
    for result in results:
        p = result.position
        corners = np.float32([(c.x, c.y) for c in
                              (p.top_left, p.top_right, p.bottom_right, p.bottom_left)])
        if not result.valid:
            unreadable = Detection(corners, None)
        elif parse_frame(result.bytes) is not None:
            return Detection(corners, result.bytes)
    return unreadable
