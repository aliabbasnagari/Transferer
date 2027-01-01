"""
Receiver tab - reads the sender's QR codes from the camera feed.
"""

import sys
import time

import cv2
import numpy as np
from typing import Optional

from PySide6.QtWidgets import (
    QWidget, QVBoxLayout, QHBoxLayout, QLabel, QPushButton,
    QComboBox, QPlainTextEdit, QProgressBar, QFrame, QFileDialog,
)
from PySide6.QtCore import Qt, QThread, Signal
from PySide6.QtGui import QFont

from core import vision
from core.progress import Progress
from core.protocol import Assembler, unpack
from .widgets import CameraFeedWidget

PREVIEW_INTERVAL = 1 / 15  # seconds; decoding runs on every camera frame
UNREADABLE_HOLD = 0.5


class CameraWorker(QThread):
    """Worker thread for camera capture and decoding."""

    code_read = Signal(bytes)            # every readable camera frame
    preview = Signal(object, object)     # image, Detection or None
    error_occurred = Signal(str)

    def __init__(self, camera_index: int = 0, parent=None):
        super().__init__(parent)
        self.camera_index = camera_index
        self._running = False
        self.cap: Optional[cv2.VideoCapture] = None

    def run(self):
        backend = cv2.CAP_DSHOW if sys.platform == "win32" else cv2.CAP_ANY
        self.cap = cv2.VideoCapture(self.camera_index, backend)
        if not self.cap.isOpened():
            self.error_occurred.emit(f"Cannot open camera {self.camera_index}")
            return

        # Without MJPG many webcams manage only about 10 frames a second at 720p.
        self.cap.set(cv2.CAP_PROP_FOURCC, cv2.VideoWriter_fourcc(*"MJPG"))
        self.cap.set(cv2.CAP_PROP_FRAME_WIDTH, 1280)
        self.cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 720)
        self.cap.set(cv2.CAP_PROP_FPS, 30)
        self._running = True
        shown_at = 0.0

        while self._running:
            ret, image = self.cap.read()
            if not ret:
                self.msleep(30)
                continue
            found = vision.decode(cv2.cvtColor(image, cv2.COLOR_BGR2GRAY))
            if found and found.frame is not None:
                self.code_read.emit(found.frame)
            if time.monotonic() - shown_at >= PREVIEW_INTERVAL:
                shown_at = time.monotonic()
                self.preview.emit(image, found)

        self.cap.release()

    def stop(self):
        self._running = False
        self.wait(2000)


class ReceiverTab(QWidget):
    """Tab for receiving data via camera."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self.worker: Optional[CameraWorker] = None
        self.is_capturing = False

        self.assembler = Assembler()
        self.progress = Progress()
        self.content = None
        self.frame_count = 0
        self.unreadable_at = 0.0

        self._build_ui()

    def _build_ui(self):
        layout = QHBoxLayout(self)
        layout.setContentsMargins(16, 16, 16, 16)
        layout.setSpacing(16)

        left_panel = QVBoxLayout()
        left_panel.setSpacing(12)

        title = QLabel("Receiver")
        title.setObjectName("titleLabel")
        title.setFont(QFont("Segoe UI", 18, QFont.Bold))
        left_panel.addWidget(title)

        subtitle = QLabel("Point camera at sender's screen to receive data")
        subtitle.setObjectName("subtitleLabel")
        left_panel.addWidget(subtitle)

        controls_group = QFrame()
        controls_group.setFrameStyle(QFrame.StyledPanel)
        controls_layout = QVBoxLayout(controls_group)
        controls_layout.setSpacing(10)

        cam_row = QHBoxLayout()
        cam_label = QLabel("Camera:")
        cam_label.setStyleSheet("font-weight: 600;")
        cam_row.addWidget(cam_label)

        self.camera_combo = QComboBox()
        for i in range(4):
            self.camera_combo.addItem(f"Camera {i}", i)
        cam_row.addWidget(self.camera_combo)
        controls_layout.addLayout(cam_row)

        left_panel.addWidget(controls_group)

        button_row = QHBoxLayout()
        self.start_button = QPushButton("▶  START")
        self.start_button.setMinimumHeight(44)
        self.start_button.setFont(QFont("Segoe UI", 13, QFont.Bold))
        self.start_button.clicked.connect(self._toggle_camera)
        button_row.addWidget(self.start_button)

        self.reset_button = QPushButton("Reset")
        self.reset_button.setObjectName("secondaryButton")
        self.reset_button.clicked.connect(self._reset)
        button_row.addWidget(self.reset_button)

        self.save_button = QPushButton("💾 Save")
        self.save_button.setObjectName("secondaryButton")
        self.save_button.setEnabled(False)
        self.save_button.clicked.connect(self._save_data)
        button_row.addWidget(self.save_button)

        left_panel.addLayout(button_row)

        status_group = QFrame()
        status_group.setFrameStyle(QFrame.StyledPanel)
        status_layout = QVBoxLayout(status_group)
        status_layout.setSpacing(8)

        self.state_label = QLabel("⬤  Waiting for signal...")
        self.state_label.setObjectName("statusLabel")
        self.state_label.setStyleSheet("color: #f85149; font-weight: 600; font-size: 14px;")
        self.state_label.setWordWrap(True)
        status_layout.addWidget(self.state_label)

        self.info_label = QLabel("Frames read: 0")
        self.info_label.setObjectName("statusLabel")
        status_layout.addWidget(self.info_label)

        self.progress_bar = QProgressBar()
        self.progress_bar.setRange(0, 100)
        self.progress_bar.setValue(0)
        self.progress_bar.setFormat("0%")
        status_layout.addWidget(self.progress_bar)

        left_panel.addWidget(status_group)
        left_panel.addStretch()

        layout.addLayout(left_panel, 1)

        right_panel = QVBoxLayout()
        right_panel.setSpacing(12)

        self.camera_feed = CameraFeedWidget()
        right_panel.addWidget(self.camera_feed, 2)

        output_label = QLabel("Received data:")
        output_label.setStyleSheet("font-weight: 600; color: #e6edf3;")
        right_panel.addWidget(output_label)

        self.output_text = QPlainTextEdit()
        self.output_text.setReadOnly(True)
        self.output_text.setPlaceholderText("Received data will appear here...")
        self.output_text.setMinimumHeight(120)
        self.output_text.setStyleSheet(
            "font-family: 'Cascadia Code', 'Consolas', monospace; font-size: 13px;"
        )
        right_panel.addWidget(self.output_text, 1)

        layout.addLayout(right_panel, 2)

    def _toggle_camera(self):
        if self.is_capturing:
            self._stop_camera()
        else:
            self._start_camera()

    def _start_camera(self):
        cam_index = self.camera_combo.currentData()
        self.worker = CameraWorker(cam_index, self)
        self.worker.code_read.connect(self._on_code)
        self.worker.preview.connect(self._on_preview)
        self.worker.error_occurred.connect(self._on_error)
        self.worker.start()

        self.is_capturing = True
        self.start_button.setText("⏹  STOP")
        self.start_button.setObjectName("stopButton")
        self.start_button.style().unpolish(self.start_button)
        self.start_button.style().polish(self.start_button)
        self.camera_combo.setEnabled(False)
        self.state_label.setText("⬤  Capturing...")
        self.state_label.setStyleSheet("color: #f0883e; font-weight: 600; font-size: 14px;")

    def _stop_camera(self):
        if self.worker:
            self.worker.stop()
            self.worker = None

        self.is_capturing = False
        self.start_button.setText("▶  START")
        self.start_button.setObjectName("")
        self.start_button.style().unpolish(self.start_button)
        self.start_button.style().polish(self.start_button)
        self.camera_combo.setEnabled(True)
        self.camera_feed.set_overlay([], "")

    def _on_error(self, message: str):
        self.state_label.setText(f"⬤  Error: {message}")
        self.state_label.setStyleSheet("color: #f85149; font-weight: 600; font-size: 14px;")
        self._stop_camera()

    def _on_code(self, frame: bytes):
        if not self.is_capturing or self.assembler.complete:
            return
        self.frame_count += 1
        if self.assembler.add(frame):
            self.progress.update(self.assembler)
            if self.assembler.complete:
                self._show_result()
        self._update_status()

    def _on_preview(self, image: np.ndarray, found):
        if not self.is_capturing:
            return
        if found is not None and found.frame is None:
            self.unreadable_at = time.monotonic()
        self.camera_feed.set_frame(image)
        self.camera_feed.set_overlay(
            [found.corners.tolist()] if found is not None else [], self._describe()[0]
        )
        self._update_status()

    def _show_result(self):
        try:
            self.content = unpack(self.assembler.data)
        except ValueError as error:
            self.output_text.setPlainText(f"⚠ {error}\nPress Reset and send it again.")
            return
        name, data = self.content
        if name is None:
            self.output_text.setPlainText(data.decode("utf-8", errors="replace"))
        else:
            self.output_text.setPlainText(
                f"File received: {name}\n{len(data):,} bytes\n\nPress Save to keep it."
            )
        self.save_button.setEnabled(True)

    def _describe(self):
        if self.assembler.complete:
            return "✓ Transfer complete!", "#3fb950"
        # A frame that changed mid-capture is normal; only report a lasting problem.
        if time.monotonic() - self.unreadable_at < UNREADABLE_HOLD and not self.assembler.total:
            return "Code found - hold steady / move closer", "#f0883e"
        if self.assembler.total:
            return self.progress.describe(self.assembler), "#58a6ff"
        return "Waiting for signal...", "#f85149"

    def _update_status(self):
        text, color = self._describe()
        self.state_label.setText(f"⬤  {text}")
        self.state_label.setStyleSheet(f"color: {color}; font-weight: 600; font-size: 14px;")
        if self.assembler.complete:
            self.info_label.setText(self.progress.summary(self.assembler))
        else:
            self.info_label.setText(f"Frames read: {self.frame_count}")

        total = self.assembler.total
        progress = 100 if self.assembler.complete else (
            self.assembler.received * 100 // total if total else 0)
        self.progress_bar.setValue(progress)
        self.progress_bar.setFormat(f"{progress}%")

    def _reset(self):
        self.assembler.reset()
        self.progress.reset()
        self.content = None
        self.frame_count = 0
        self.output_text.clear()
        self.save_button.setEnabled(False)
        self._update_status()

    def _save_data(self):
        if self.content is None:
            return
        name, data = self.content

        filepath, _ = QFileDialog.getSaveFileName(
            self, "Save Received Data", name or "received.txt", "All Files (*)"
        )
        if filepath:
            try:
                with open(filepath, "wb") as f:
                    f.write(data)
                self.state_label.setText(f"✓ Saved to {filepath}")
                self.state_label.setStyleSheet("color: #3fb950; font-weight: 600; font-size: 14px;")
            except OSError as e:
                self.state_label.setText(f"✗ Save failed: {e}")
                self.state_label.setStyleSheet("color: #f85149; font-weight: 600; font-size: 14px;")

    def closeEvent(self, event):
        self._stop_camera()
        super().closeEvent(event)
