"""
Sender tab - displays bit grid for optical transmission.
"""

import os

from PySide6.QtWidgets import (
    QWidget, QVBoxLayout, QHBoxLayout, QLabel, QPushButton,
    QSlider, QComboBox, QTextEdit, QProgressBar, QFrame, QFileDialog,
)
from PySide6.QtCore import Qt, QTimer, Signal
from PySide6.QtGui import QFont

from core.protocol import (
    DENSE, MAX_CONTENT_BYTES, STANDARD, encode_frames, pack_file, pack_text,
)
from .widgets import BitGridWidget


class SenderTab(QWidget):
    """Tab for sending data via optical bit grid."""

    transfer_complete = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.is_sending = False
        self.frames: list = []
        self.frame_index = 0
        self.pass_count = 1
        self.file = None  # (name, bytes) when sending a file instead of text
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

        input_label = QLabel("Message or file to send:")
        input_label.setStyleSheet("font-weight: 600; color: #e6edf3;")
        input_layout.addWidget(input_label)

        self.text_input = QTextEdit()
        self.text_input.setPlaceholderText("Type your message here...")
        self.text_input.setFixedHeight(100)
        self.text_input.setText("Hello from Transferer!")
        input_layout.addWidget(self.text_input)

        file_row = QHBoxLayout()
        self.file_button = QPushButton("Choose file…")
        self.file_button.setObjectName("secondaryButton")
        self.file_button.clicked.connect(self._choose_file)
        file_row.addWidget(self.file_button)
        self.remove_button = QPushButton("Remove")
        self.remove_button.setObjectName("secondaryButton")
        self.remove_button.clicked.connect(lambda: self._set_file(None))
        self.remove_button.setVisible(False)
        file_row.addWidget(self.remove_button)
        input_layout.addLayout(file_row)

        self.file_label = QLabel()
        self.file_label.setWordWrap(True)
        self.file_label.setTextFormat(Qt.PlainText)
        self.file_label.setVisible(False)
        input_layout.addWidget(self.file_label)

        left_panel.addWidget(input_group)

        controls_group = QFrame()
        controls_group.setFrameStyle(QFrame.StyledPanel)
        controls_layout = QVBoxLayout(controls_group)
        controls_layout.setSpacing(10)

        grid_row = QHBoxLayout()
        grid_label = QLabel("Grid:")
        grid_label.setStyleSheet("font-weight: 600;")
        grid_row.addWidget(grid_label)
        self.grid_combo = QComboBox()
        self.grid_combo.addItem("Standard (most reliable)", STANDARD)
        self.grid_combo.addItem("Dense (about 8x faster)", DENSE)
        grid_row.addWidget(self.grid_combo)
        grid_row.addStretch()
        controls_layout.addLayout(grid_row)

        speed_row = QHBoxLayout()
        speed_label = QLabel("Speed:")
        speed_label.setStyleSheet("font-weight: 600;")
        speed_row.addWidget(speed_label)

        self.speed_slider = QSlider(Qt.Horizontal)
        self.speed_slider.setRange(50, 500)
        self.speed_slider.setValue(200)
        self.speed_slider.setTickInterval(50)
        speed_row.addWidget(self.speed_slider)

        self.speed_value_label = QLabel("200ms")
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

        self.grid_widget = BitGridWidget()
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

    def _choose_file(self):
        path, _ = QFileDialog.getOpenFileName(self, "Choose a file to send")
        if not path:
            return
        try:
            with open(path, "rb") as handle:
                data = handle.read(MAX_CONTENT_BYTES + 1)
            pack_file(os.path.basename(path), data)  # rejects oversized files
        except (OSError, ValueError) as error:
            self.status_label.setText(f"⚠ {error}")
            return
        self._set_file((os.path.basename(path), data))

    def _set_file(self, file):
        self.file = file
        self.text_input.setVisible(file is None)
        self.file_label.setVisible(file is not None)
        self.remove_button.setVisible(file is not None)
        if file:
            self.file_label.setText(f"📄 {file[0]}  ({len(file[1]):,} bytes)")
        # Files are large, so default to the fast grid for them.
        self.grid_combo.setCurrentIndex(self.grid_combo.findData(DENSE if file else STANDARD))
        self.status_label.setText("Ready to send")

    def _set_inputs_enabled(self, enabled: bool):
        for widget in (self.text_input, self.file_button, self.remove_button, self.grid_combo):
            widget.setEnabled(enabled)

    def _toggle_sending(self):
        if self.is_sending:
            self._stop_sending()
        else:
            self._start_sending()

    def _start_sending(self):
        try:
            if self.file:
                message = pack_file(*self.file)
            else:
                message = pack_text(self.text_input.toPlainText())
            self.frames = encode_frames(message, self.grid_combo.currentData())
        except ValueError as error:
            self.status_label.setText(f"⚠ {error}")
            return

        self.frame_index = 0
        self.pass_count = 1
        self.is_sending = True

        self.send_button.setText("⏹  STOP")
        self.send_button.setObjectName("stopButton")
        self.send_button.style().unpolish(self.send_button)
        self.send_button.style().polish(self.send_button)
        self._set_inputs_enabled(False)

        self._animate()
        self.timer.start(self.speed_slider.value())

    def _stop_sending(self):
        self.is_sending = False
        self.timer.stop()

        self.send_button.setText("▶  SEND")
        self.send_button.setObjectName("")
        self.send_button.style().unpolish(self.send_button)
        self.send_button.style().polish(self.send_button)
        self._set_inputs_enabled(True)

        self._clear_grid()
        self.status_label.setText("Stopped")
        self.transfer_complete.emit()

    def _clear_grid(self):
        if not self.is_sending:
            self.grid_widget.set_frame(None)
            self.progress_bar.setValue(0)
            self.progress_bar.setFormat("Ready")
            self.status_label.setText("Ready to send")

    def _animate(self):
        if not self.is_sending:
            return
        if self.frame_index >= len(self.frames):
            self.frame_index = 0
            self.pass_count += 1

        self.grid_widget.set_frame(self.frames[self.frame_index])
        self.frame_index += 1

        progress = self.frame_index * 100 // len(self.frames)
        self.progress_bar.setValue(progress)
        self.progress_bar.setFormat(f"{progress}%")
        seconds = len(self.frames) * self.speed_slider.value() // 1000
        self.status_label.setText(
            f"Frame {self.frame_index}/{len(self.frames)}  •  pass {self.pass_count}"
            f" ({seconds // 60}:{seconds % 60:02d} each)  •  press STOP once the receiver is done"
        )
