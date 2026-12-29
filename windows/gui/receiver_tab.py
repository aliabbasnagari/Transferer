"""
Receiver tab - captures camera feed and decodes optical bit grid.
"""

import cv2
import numpy as np
from typing import Optional, List, Tuple

from PySide6.QtWidgets import (
    QWidget, QVBoxLayout, QHBoxLayout, QLabel, QPushButton,
    QComboBox, QPlainTextEdit, QProgressBar, QFrame, QFileDialog,
)
from PySide6.QtCore import Qt, QTimer, QThread, Signal
from PySide6.QtGui import QFont

from core.protocol import SYNC_BYTE, SYNC_COUNT, START_DELIMITER
from .widgets import CameraFeedWidget


class CameraWorker(QThread):
    """Worker thread for non-blocking camera capture."""

    frame_captured = Signal(object)
    error_occurred = Signal(str)

    def __init__(self, camera_index: int = 0, parent=None):
        super().__init__(parent)
        self.camera_index = camera_index
        self._running = False
        self.cap: Optional[cv2.VideoCapture] = None

    def run(self):
        self.cap = cv2.VideoCapture(self.camera_index)
        if not self.cap.isOpened():
            self.error_occurred.emit(f"Cannot open camera {self.camera_index}")
            return

        self.cap.set(cv2.CAP_PROP_FRAME_WIDTH, 1280)
        self.cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 720)
        self._running = True

        while self._running:
            ret, frame = self.cap.read()
            if ret:
                self.frame_captured.emit(frame)
            else:
                self.msleep(30)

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

        self.grid_cols = 2
        self.grid_rows = 4
        self.grid_size = self.grid_cols * self.grid_rows

        self.state = "WAITING"
        self.sync_count = 0
        self.bits_buffer = bytearray()
        self.expected_length = 0
        self.received_data = b""
        self.checksum = 0
        self.frame_count = 0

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

        grid_row = QHBoxLayout()
        grid_label = QLabel("Grid size:")
        grid_label.setStyleSheet("font-weight: 600;")
        grid_row.addWidget(grid_label)

        self.grid_combo = QComboBox()
        self.grid_combo.addItem("2x4  (Android)", (2, 4))
        self.grid_combo.addItem("3x5  (PC)", (3, 5))
        self.grid_combo.setCurrentIndex(0)
        grid_row.addWidget(self.grid_combo)
        grid_row.addStretch()
        controls_layout.addLayout(grid_row)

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
        status_layout.addWidget(self.state_label)

        self.info_label = QLabel("Frames: 0  •  Sync: 0/6")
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

        self.grid_combo.currentIndexChanged.connect(self._on_grid_changed)

    def _on_grid_changed(self, index: int):
        cols, rows = self.grid_combo.currentData()
        self.grid_cols = cols
        self.grid_rows = rows
        self.grid_size = cols * rows
        self._reset()

    def _toggle_camera(self):
        if self.is_capturing:
            self._stop_camera()
        else:
            self._start_camera()

    def _start_camera(self):
        cam_index = self.camera_combo.currentData()
        self.worker = CameraWorker(cam_index, self)
        self.worker.frame_captured.connect(self._on_frame)
        self.worker.error_occurred.connect(self._on_error)
        self.worker.start()

        self.is_capturing = True
        self.start_button.setText("⏹  STOP")
        self.start_button.setObjectName("stopButton")
        self.start_button.style().unpolish(self.start_button)
        self.start_button.style().polish(self.start_button)
        self.camera_combo.setEnabled(False)
        self.grid_combo.setEnabled(False)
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
        self.grid_combo.setEnabled(True)
        self.camera_feed.set_overlay([], "")

    def _on_error(self, message: str):
        self.state_label.setText(f"⬤  Error: {message}")
        self.state_label.setStyleSheet("color: #f85149; font-weight: 600; font-size: 14px;")
        self._stop_camera()

    def _on_frame(self, frame: np.ndarray):
        self.frame_count += 1

        overlay_rects = []
        status_text = ""

        if self.state == "WAITING":
            status_text = "Waiting for signal..."
        elif self.state == "SYNCING":
            status_text = f"Syncing... ({self.sync_count}/{SYNC_COUNT})"
        elif self.state == "RECEIVING":
            received = len(self.received_data)
            status_text = f"Receiving... ({received}/{self.expected_length})"
        elif self.state == "COMPLETE":
            status_text = "✓ Transfer complete!"
        elif self.state == "ERROR":
            status_text = "✗ Error - checksum mismatch"

        grid_region, bbox = self._detect_grid(frame)
        if bbox:
            overlay_rects.append(bbox)

        self.camera_feed.set_frame(frame)
        self.camera_feed.set_overlay(overlay_rects, status_text)

        if grid_region is not None:
            self._process_grid(grid_region)

        self._update_status()

    def _detect_grid(self, frame: np.ndarray) -> Tuple[Optional[np.ndarray], Optional[Tuple]]:
        gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
        _, thresh = cv2.threshold(gray, 127, 255, cv2.THRESH_BINARY)
        contours, _ = cv2.findContours(thresh, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)

        if not contours:
            return None, None

        largest = max(contours, key=cv2.contourArea)
        x, y, w, h = cv2.boundingRect(largest)

        if w < 80 or h < 80:
            return None, None

        aspect = w / h
        expected = self.grid_cols / self.grid_rows
        if abs(aspect - expected) > 0.6:
            return None, None

        return frame[y:y+h, x:x+w], (x, y, w, h)

    def _process_grid(self, grid_region: np.ndarray):
        cell_h = grid_region.shape[0] // self.grid_rows
        cell_w = grid_region.shape[1] // self.grid_cols

        bits: List[int] = []
        for row in range(self.grid_rows):
            for col in range(self.grid_cols):
                y1 = row * cell_h + cell_h // 4
                y2 = (row + 1) * cell_h - cell_h // 4
                x1 = col * cell_w + cell_w // 4
                x2 = (col + 1) * cell_w - cell_w // 4

                cell = grid_region[y1:y2, x1:x2]
                if cell.size == 0:
                    bits.append(0)
                    continue

                gray_cell = cv2.cvtColor(cell, cv2.COLOR_BGR2GRAY)
                avg = np.mean(gray_cell)
                bits.append(1 if avg > 127 else 0)

        byte_val = 0
        for i, bit in enumerate(bits[:8]):
            byte_val = (byte_val << 1) | bit

        self._handle_byte(byte_val)

    def _handle_byte(self, byte_val: int):
        if self.state == "WAITING":
            if byte_val == SYNC_BYTE:
                self.sync_count = 1
                self.state = "SYNCING"

        elif self.state == "SYNCING":
            if byte_val == SYNC_BYTE:
                self.sync_count += 1
                if self.sync_count >= SYNC_COUNT:
                    self.state = "RECEIVING"
            elif byte_val == START_DELIMITER:
                self.state = "RECEIVING"
            else:
                self.sync_count = 0
                self.state = "WAITING"

        elif self.state == "RECEIVING":
            self.bits_buffer.append(byte_val)

            if len(self.bits_buffer) == 1:
                self.expected_length = byte_val
            elif len(self.bits_buffer) > 1:
                data_idx = len(self.bits_buffer) - 2
                if data_idx < self.expected_length:
                    self.received_data += bytes([byte_val])
                else:
                    self.checksum = byte_val
                    self._verify()

    def _verify(self):
        calculated = sum(self.received_data) & 0xFF
        if calculated == self.checksum:
            self.state = "COMPLETE"
            self.save_button.setEnabled(True)
            try:
                text = self.received_data.decode("utf-8")
            except UnicodeDecodeError:
                text = self.received_data.hex()
            self.output_text.setPlainText(text)
        else:
            self.state = "ERROR"

    def _update_status(self):
        state_colors = {
            "WAITING": "#f85149",
            "SYNCING": "#f0883e",
            "RECEIVING": "#58a6ff",
            "COMPLETE": "#3fb950",
            "ERROR": "#f85149",
        }

        state_icons = {
            "WAITING": "⬤",
            "SYNCING": "◐",
            "RECEIVING": "◉",
            "COMPLETE": "✓",
            "ERROR": "✗",
        }

        state_texts = {
            "WAITING": "Waiting for signal...",
            "SYNCING": "Syncing...",
            "RECEIVING": "Receiving data...",
            "COMPLETE": "Transfer complete!",
            "ERROR": "Error - checksum mismatch",
        }

        color = state_colors.get(self.state, "#8b949e")
        icon = state_icons.get(self.state, "⬤")
        text = state_texts.get(self.state, self.state)

        self.state_label.setText(f"{icon}  {text}")
        self.state_label.setStyleSheet(f"color: {color}; font-weight: 600; font-size: 14px;")

        self.info_label.setText(
            f"Frames: {self.frame_count}  •  Sync: {self.sync_count}/{SYNC_COUNT}"
        )

        if self.state == "RECEIVING" and self.expected_length > 0:
            progress = int((len(self.received_data) / self.expected_length) * 100)
            self.progress_bar.setValue(progress)
            self.progress_bar.setFormat(f"{progress}%")
        elif self.state == "COMPLETE":
            self.progress_bar.setValue(100)
            self.progress_bar.setFormat("100%")
        else:
            self.progress_bar.setValue(0)
            self.progress_bar.setFormat("0%")

    def _reset(self):
        self.state = "WAITING"
        self.sync_count = 0
        self.bits_buffer = bytearray()
        self.expected_length = 0
        self.received_data = b""
        self.checksum = 0
        self.frame_count = 0
        self.output_text.clear()
        self.save_button.setEnabled(False)
        self._update_status()

    def _save_data(self):
        if not self.received_data:
            return

        filepath, _ = QFileDialog.getSaveFileName(
            self, "Save Received Data", "received.txt",
            "Text Files (*.txt);;All Files (*)"
        )
        if filepath:
            try:
                with open(filepath, "wb") as f:
                    f.write(self.received_data)
                self.state_label.setText(f"✓ Saved to {filepath}")
                self.state_label.setStyleSheet("color: #3fb950; font-weight: 600; font-size: 14px;")
            except Exception as e:
                self.state_label.setText(f"✗ Save failed: {e}")
                self.state_label.setStyleSheet("color: #f85149; font-weight: 600; font-size: 14px;")

    def closeEvent(self, event):
        self._stop_camera()
        super().closeEvent(event)