"""
Custom widgets for Transferer GUI.
"""

from PySide6.QtWidgets import QWidget, QSizePolicy
from PySide6.QtGui import QPainter, QColor, QPen, QImage, QPixmap
from PySide6.QtCore import Qt, QRectF, Signal, QSize
import cv2
import numpy as np


class BitGridWidget(QWidget):
    """Custom widget that draws the bit grid for sending."""

    def __init__(self, parent=None, cols: int = 2, rows: int = 4):
        super().__init__(parent)
        self.cols = cols
        self.rows = rows
        self.bits = [0] * (cols * rows)
        self.setMinimumSize(200, 200)
        self.setSizePolicy(QSizePolicy.Expanding, QSizePolicy.Expanding)
        self.setStyleSheet("background-color: #0d1117; border-radius: 8px;")

    def set_grid_size(self, cols: int, rows: int):
        self.cols = cols
        self.rows = rows
        self.bits = [0] * (cols * rows)
        self.update()

    def set_bits(self, bits: list):
        self.bits = bits[: self.cols * self.rows]
        self.update()

    def clear(self):
        self.bits = [0] * (self.cols * self.rows)
        self.update()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.Antialiasing)

        w = self.width()
        h = self.height()

        painter.fillRect(0, 0, w, h, QColor("#0d1117"))

        padding = 24
        avail_w = w - 2 * padding
        avail_h = h - 2 * padding

        if avail_w <= 0 or avail_h <= 0:
            return

        cell_size = min(avail_w / self.cols, avail_h / self.rows)
        grid_w = cell_size * self.cols
        grid_h = cell_size * self.rows

        start_x = (w - grid_w) / 2
        start_y = (h - grid_h) / 2

        for row in range(self.rows):
            for col in range(self.cols):
                idx = row * self.cols + col
                is_black = self.bits[idx] if idx < len(self.bits) else False

                x = start_x + col * cell_size
                y = start_y + row * cell_size

                color = QColor("#000000") if is_black else QColor("#ffffff")
                painter.fillRect(QRectF(x, y, cell_size, cell_size), color)

                pen = QPen(QColor("#30363d"), 1.5)
                painter.setPen(pen)
                painter.drawRect(QRectF(x, y, cell_size, cell_size))

        border_pen = QPen(QColor("#58a6ff"), 3)
        painter.setPen(border_pen)
        painter.setBrush(Qt.NoBrush)
        painter.drawRoundedRect(
            QRectF(start_x - 4, start_y - 4, grid_w + 8, grid_h + 8), 6, 6
        )

        painter.end()


class CameraFeedWidget(QWidget):
    """Widget that displays the live camera feed with grid overlay."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self._pixmap: QPixmap = QPixmap()
        self._overlay_rects: list = []
        self._status_text: str = ""
        self.setMinimumSize(400, 300)
        self.setSizePolicy(QSizePolicy.Expanding, QSizePolicy.Expanding)
        self.setStyleSheet("background-color: #0d1117; border-radius: 8px;")

    def set_frame(self, frame: np.ndarray):
        """Set a BGR numpy frame from OpenCV."""
        if frame is None or frame.size == 0:
            return

        h, w, ch = frame.shape
        bytes_per_line = ch * w
        rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
        qimg = QImage(rgb.data, w, h, bytes_per_line, QImage.Format_RGB888)
        self._pixmap = QPixmap.fromImage(qimg)
        self.update()

    def set_overlay(self, rects: list, status_text: str = ""):
        """Set overlay rectangles [(x, y, w, h), ...] and status text."""
        self._overlay_rects = rects
        self._status_text = status_text
        self.update()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.Antialiasing)

        w = self.width()
        h = self.height()

        painter.fillRect(0, 0, w, h, QColor("#0d1117"))

        if not self._pixmap.isNull():
            scaled = self._pixmap.scaled(
                w, h, Qt.KeepAspectRatio, Qt.SmoothTransformation
            )
            x = (w - scaled.width()) / 2
            y = (h - scaled.height()) / 2

            scale_x = scaled.width() / self._pixmap.width()
            scale_y = scaled.height() / self._pixmap.height()

            painter.drawPixmap(int(x), int(y), scaled)

            for rect in self._overlay_rects:
                rx, ry, rw, rh = rect
                ox = x + rx * scale_x
                oy = y + ry * scale_y
                ow = rw * scale_x
                oh = rh * scale_y

                pen = QPen(QColor("#3fb950"), 2.5)
                painter.setPen(pen)
                painter.setBrush(Qt.NoBrush)
                painter.drawRect(QRectF(ox, oy, ow, oh))

            if self._status_text:
                painter.setPen(QColor("#ffffff"))
                font = painter.font()
                font.setPointSize(14)
                font.setBold(True)
                painter.setFont(font)

                bg_rect = QRectF(10, 10, 300, 36)
                painter.setBrush(QColor(0, 0, 0, 180))
                painter.setPen(Qt.NoPen)
                painter.drawRoundedRect(bg_rect, 6, 6)

                painter.setPen(QColor("#3fb950"))
                painter.drawText(QRectF(18, 14, 280, 28), self._status_text)
        else:
            painter.setPen(QColor("#484f58"))
            font = painter.font()
            font.setPointSize(16)
            painter.setFont(font)
            painter.drawText(
                QRectF(0, 0, w, h), Qt.AlignCenter, "Camera feed not active"
            )

        painter.end()