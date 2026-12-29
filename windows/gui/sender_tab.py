"""
Sender tab - displays bit grid for optical transmission.
"""

from PySide6.QtWidgets import (
    QWidget, QVBoxLayout, QHBoxLayout, QLabel, QPushButton,
    QSlider, QComboBox, QTextEdit, QProgressBar, QFrame,
)
from PySide6.QtCore import Qt, QTimer, Signal
from PySide6.QtGui import QFont

from core.protocol import encode_message, bytes_to_bits
from .widgets import BitGridWidget


class SenderTab(QWidget):
    """Tab for sending data via optical bit grid."""

    transfer_complete = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.is_sending = False
        self.all_bits: list = []
        self.current_bit_index = 0
        self.timer = QTimer(self)
        self.timer.timeout.connect(self._animate)
        self._build_ui()

    def _build_ui(self):
        layout = QHBoxLayout(self)
        layout.setContentsMargins(16, 16, 16, 16)
        layout.setSpacing(16)

        left_panel = QVBoxLayout()
        left_panel.setSpacing(12)

        title = QLabel("Sender")
        title.setObjectName("titleLabel")
        title.setFont(QFont("Segoe UI", 18, QFont.Bold))
        left_panel.addWidget(title)

        subtitle = QLabel("Display data as a bit grid for camera reception")
        subtitle.setObjectName("subtitleLabel")
        left_panel.addWidget(subtitle)

        input_group = QFrame()
        input_group.setFrameStyle(QFrame.StyledPanel)
        input_layout = QVBoxLayout(input_group)
        input_layout.setSpacing(8)

        input_label = QLabel("Message to send:")
        input_label.setStyleSheet("font-weight: 600; color: #e6edf3;")
        input_layout.addWidget(input_label)

        self.text_input = QTextEdit()
        self.text_input.setPlaceholderText("Type your message here...")
        self.text_input.setFixedHeight(100)
        self.text_input.setText("Hello from Transferer!")
        input_layout.addWidget(self.text_input)

        left_panel.addWidget(input_group)

        controls_group = QFrame()
        controls_group.setFrameStyle(QFrame.StyledPanel)
        controls_layout = QVBoxLayout(controls_group)
        controls_layout.setSpacing(10)

        grid_row = QHBoxLayout()
        grid_label = QLabel("Grid size:")
        grid_label.setStyleSheet("font-weight: 600;")
        grid_row.addWidget(grid_label)

        self.grid_combo = QComboBox()
        self.grid_combo.addItem("2x4  (Android - 8 bits/frame)", (2, 4))
        self.grid_combo.addItem("3x5  (PC - 15 bits/frame)", (3, 5))
        self.grid_combo.setCurrentIndex(0)
        grid_row.addWidget(self.grid_combo)
        grid_row.addStretch()
        controls_layout.addLayout(grid_row)

        speed_row = QHBoxLayout()
        speed_label = QLabel("Speed:")
        speed_label.setStyleSheet("font-weight: 600;")
        speed_row.addWidget(speed_label)

        self.speed_slider = QSlider(Qt.Horizontal)
        self.speed_slider.setRange(50, 500)
        self.speed_slider.setValue(150)
        self.speed_slider.setTickInterval(50)
        speed_row.addWidget(self.speed_slider)

        self.speed_value_label = QLabel("150ms")
        self.speed_value_label.setFixedWidth(50)
        self.speed_value_label.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
        speed_row.addWidget(self.speed_value_label)

        self.speed_slider.valueChanged.connect(
            lambda v: self.speed_value_label.setText(f"{v}ms")
        )
        controls_layout.addLayout(speed_row)

        left_panel.addWidget(controls_group)

        button_row = QHBoxLayout()
        self.send_button = QPushButton("▶  SEND")
        self.send_button.setMinimumHeight(44)
        self.send_button.setFont(QFont("Segoe UI", 13, QFont.Bold))
        self.send_button.clicked.connect(self._toggle_sending)
        button_row.addWidget(self.send_button)

        self.clear_button = QPushButton("Clear")
        self.clear_button.setObjectName("secondaryButton")
        self.clear_button.clicked.connect(self._clear_grid)
        button_row.addWidget(self.clear_button)

        left_panel.addLayout(button_row)
        left_panel.addStretch()

        layout.addLayout(left_panel, 1)

        right_panel = QVBoxLayout()
        right_panel.setSpacing(12)

        self.grid_widget = BitGridWidget(cols=2, rows=4)
        right_panel.addWidget(self.grid_widget, 1)

        self.progress_bar = QProgressBar()
        self.progress_bar.setRange(0, 100)
        self.progress_bar.setValue(0)
        self.progress_bar.setTextVisible(True)
        self.progress_bar.setFormat("Ready")
        right_panel.addWidget(self.progress_bar)

        self.status_label = QLabel("Ready to send")
        self.status_label.setObjectName("statusLabel")
        self.status_label.setAlignment(Qt.AlignCenter)
        right_panel.addWidget(self.status_label)

        layout.addLayout(right_panel, 2)

        self.grid_combo.currentIndexChanged.connect(self._on_grid_changed)

    def _on_grid_changed(self, index: int):
        cols, rows = self.grid_combo.currentData()
        self.grid_widget.set_grid_size(cols, rows)

    def _toggle_sending(self):
        if self.is_sending:
            self._stop_sending()
        else:
            self._start_sending()

    def _start_sending(self):
        text = self.text_input.toPlainText().strip()
        if not text:
            self.status_label.setText("⚠ Enter a message first")
            return

        cols, rows = self.grid_combo.currentData()
        encoded = encode_message(text)
        self.all_bits = bytes_to_bits(encoded)
        self.current_bit_index = 0
        self.is_sending = True

        self.send_button.setText("⏹  STOP")
        self.send_button.setObjectName("stopButton")
        self.send_button.style().unpolish(self.send_button)
        self.send_button.style().polish(self.send_button)
        self.text_input.setEnabled(False)
        self.grid_combo.setEnabled(False)

        self.timer.start(self.speed_slider.value())
        self.status_label.setText("Sending...")

    def _stop_sending(self):
        self.is_sending = False
        self.timer.stop()

        self.send_button.setText("▶  SEND")
        self.send_button.setObjectName("")
        self.send_button.style().unpolish(self.send_button)
        self.send_button.style().polish(self.send_button)
        self.text_input.setEnabled(True)
        self.grid_combo.setEnabled(True)

        self.grid_widget.clear()
        self.progress_bar.setValue(100)
        self.progress_bar.setFormat("Complete!")
        self.status_label.setText("✓ Transfer complete!")
        self.transfer_complete.emit()

    def _clear_grid(self):
        if not self.is_sending:
            self.grid_widget.clear()
            self.progress_bar.setValue(0)
            self.progress_bar.setFormat("Ready")
            self.status_label.setText("Ready to send")

    def _animate(self):
        if not self.is_sending:
            return

        cols, rows = self.grid_combo.currentData()
        bits_per_frame = cols * rows

        frame_bits = []
        for i in range(bits_per_frame):
            idx = self.current_bit_index + i
            if idx < len(self.all_bits):
                frame_bits.append(self.all_bits[idx])
            else:
                frame_bits.append(0)

        self.grid_widget.set_bits(frame_bits)

        total_frames = (len(self.all_bits) + bits_per_frame - 1) // bits_per_frame
        current_frame = self.current_bit_index // bits_per_frame + 1
        progress = int((current_frame / total_frames) * 100)

        self.progress_bar.setValue(progress)
        self.progress_bar.setFormat(f"{progress}%")
        self.status_label.setText(
            f"Frame {current_frame}/{total_frames}  •  {progress}%"
        )

        self.current_bit_index += bits_per_frame

        if self.current_bit_index >= len(self.all_bits):
            self._stop_sending()