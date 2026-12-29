"""
Main window for Transferer GUI application.
"""

from PySide6.QtWidgets import (
    QMainWindow, QTabWidget, QWidget, QVBoxLayout, QLabel,
    QStatusBar, QFrame,
)
from PySide6.QtCore import Qt
from PySide6.QtGui import QFont, QIcon

from .sender_tab import SenderTab
from .receiver_tab import ReceiverTab


class MainWindow(QMainWindow):
    """Main application window with sender/receiver tabs."""

    def __init__(self):
        super().__init__()
        self.setWindowTitle("Transferer - Optical Data Transfer")
        self.setMinimumSize(1000, 700)
        self.resize(1200, 800)
        self._build_ui()

    def _build_ui(self):
        central = QWidget()
        self.setCentralWidget(central)

        layout = QVBoxLayout(central)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(0)

        header = QFrame()
        header.setFrameStyle(QFrame.StyledPanel)
        header.setStyleSheet("""
            QFrame {
                background-color: #161b22;
                border-bottom: 1px solid #30363d;
                padding: 12px 20px;
            }
        """)
        header_layout = QVBoxLayout(header)
        header_layout.setContentsMargins(20, 12, 20, 12)
        header_layout.setSpacing(4)

        app_title = QLabel("⬡  Transferer")
        app_title.setFont(QFont("Segoe UI", 20, QFont.Bold))
        app_title.setStyleSheet("color: #58a6ff; letter-spacing: 1px;")
        header_layout.addWidget(app_title)

        app_subtitle = QLabel("Optical bit-by-bit data transfer via camera and screen")
        app_subtitle.setStyleSheet("color: #8b949e; font-size: 12px;")
        header_layout.addWidget(app_subtitle)

        layout.addWidget(header)

        self.tabs = QTabWidget()
        self.tabs.setDocumentMode(True)
        self.tabs.setTabPosition(QTabWidget.North)

        self.sender_tab = SenderTab()
        self.receiver_tab = ReceiverTab()

        self.tabs.addTab(self.sender_tab, "📤  Send")
        self.tabs.addTab(self.receiver_tab, "📥  Receive")

        layout.addWidget(self.tabs)

        status_bar = QStatusBar()
        status_bar.showMessage("Ready")
        self.setStatusBar(status_bar)

        self.sender_tab.transfer_complete.connect(
            lambda: status_bar.showMessage("Transfer complete!", 3000)
        )