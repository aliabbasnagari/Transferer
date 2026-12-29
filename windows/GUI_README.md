# Transferer GUI - PySide6 Application

A modern, feature-rich optical data transfer application with a beautiful dark-themed GUI.

## Features

### 🎨 Modern UI
- **Dark theme** inspired by GitHub's design
- **Responsive layout** that adapts to window size
- **Smooth animations** and visual feedback
- **Color-coded status indicators** for easy monitoring

### 📤 Sender Tab
- **Text input** with placeholder hints
- **Grid size selector** (2×4 for Android, 3×5 for PC)
- **Adjustable speed** slider (50-500ms per frame)
- **Live grid preview** with animated bit display
- **Progress tracking** with visual progress bar
- **Start/Stop controls** with clear visual states

### 📥 Receiver Tab
- **Live camera feed** with grid detection overlay
- **Automatic grid detection** using OpenCV contour analysis
- **Real-time bit sampling** and decoding
- **Multi-camera support** (select from dropdown)
- **Progress tracking** during reception
- **Data output** with monospace font for clarity
- **Save functionality** to export received data

### 🔧 Technical Features
- **Non-blocking camera capture** using QThread
- **Protocol validation** with checksum verification
- **Error handling** with user-friendly messages
- **Responsive UI** that never freezes

## Project Structure

```
windows/
├── app.py                 # Main application entry point
├── core/
│   ├── __init__.py
│   └── protocol.py        # Shared encoding/decoding logic
├── gui/
│   ├── __init__.py
│   ├── styles.py          # Dark theme stylesheet
│   ├── widgets.py         # Custom widgets (BitGrid, CameraFeed)
│   ├── sender_tab.py      # Sender panel
│   ├── receiver_tab.py    # Receiver panel
│   └── main_window.py     # Main window with tabs
├── requirements.txt       # Python dependencies
├── test_gui.py           # Structure verification test
├── receiver.py           # CLI receiver (legacy)
├── sender.py             # CLI sender (legacy)
├── simulate.py           # End-to-end simulation
├── visualize.py          # Grid visualization tool
└── test_protocol.py      # Protocol unit tests
```

## Installation

### Prerequisites
- Python 3.8+
- Windows/Linux/macOS
- Webcam (for receiver functionality)

### Setup

1. **Navigate to the windows directory:**
   ```bash
   cd windows
   ```

2. **Create and activate virtual environment:**
   ```bash
   # Windows
   python -m venv .venv
   .venv\Scripts\activate

   # Linux/macOS
   python3 -m venv .venv
   source .venv/bin/activate
   ```

3. **Install dependencies:**
   ```bash
   pip install -r requirements.txt
   ```

## Usage

### Running the GUI Application

```bash
python app.py
```

The application will open with two tabs:

### Sender Tab

1. **Enter your message** in the text area
2. **Select grid size:**
   - **2×4 (Android)** - 8 bits per frame, optimal for phone screens
   - **3×5 (PC)** - 15 bits per frame, better for larger displays
3. **Adjust speed** using the slider (lower = faster, higher = more reliable)
4. **Click "SEND"** to start transmission
5. **Watch the grid** animate as data is sent
6. **Monitor progress** with the progress bar

**Tips:**
- Increase screen brightness for better reception
- Use slower speeds (200-300ms) for reliable transfer
- Keep the display steady during transmission

### Receiver Tab

1. **Select camera** from the dropdown (if multiple cameras available)
2. **Match grid size** to the sender's configuration
3. **Click "START"** to activate camera
4. **Point camera** at the sender's screen
5. **Watch the status** indicators:
   - 🔴 **Red** - Waiting for signal
   - 🟠 **Orange** - Syncing
   - 🔵 **Blue** - Receiving data
   - 🟢 **Green** - Transfer complete
6. **View received data** in the output area
7. **Click "Save"** to export to file

**Tips:**
- Keep camera 20-50cm from sender's screen
- Ensure good lighting (avoid glare)
- Keep camera steady and focused
- Use "Reset" to start over if needed

## Protocol

The application uses a robust protocol for reliable data transfer:

```
[SYNC: 0xAA × 6] [START: 0x55] [LENGTH: 1 byte] [DATA: N bytes] [CHECKSUM: 1 byte]
```

- **SYNC (6 bytes):** 0xAA repeated for synchronization
- **START (1 byte):** 0x55 delimiter marking data start
- **LENGTH (1 byte):** Number of data bytes (max 255)
- **DATA (N bytes):** The actual payload (UTF-8 encoded)
- **CHECKSUM (1 byte):** Sum of all data bytes (mod 256)

## Grid Encoding

Bits are displayed as black/white squares:
- **Black (█)** = Bit 1
- **White ( )** = Bit 0

**Reading order:** Left to right, top to bottom

### 2×4 Grid (Android)
```
[bit7] [bit6]
[bit5] [bit4]
[bit3] [bit2]
[bit1] [bit0]
```

### 3×5 Grid (PC)
```
[bit14] [bit13] [bit12]
[bit11] [bit10] [bit9]
[bit8]  [bit7]  [bit6]
[bit5]  [bit4]  [bit3]
[bit2]  [bit1]  [bit0]
```

## Testing

### Run Structure Tests
```bash
python test_gui.py
```

This verifies:
- All files exist
- Core protocol works correctly
- GUI modules have valid syntax

### Run Protocol Tests
```bash
python test_protocol.py
```

Tests encoding/decoding with various messages.

### Run Simulation
```bash
python simulate.py
```

Simulates complete transfer without hardware.

## Troubleshooting

### Camera Not Found
- Check camera permissions
- Try different camera index in dropdown
- Ensure no other app is using the camera

### Poor Reception
- Increase screen brightness on sender
- Improve lighting conditions
- Reduce transfer speed
- Keep devices closer together
- Ensure camera is focused

### "Checksum Mismatch" Error
- Transfer was corrupted (try again)
- Slow down transfer speed
- Improve camera quality or lighting
- Ensure stable connection

### GUI Won't Start
- Verify Python version: `python --version` (need 3.8+)
- Reinstall dependencies: `pip install -r requirements.txt`
- Check PySide6 installation: `python -c "import PySide6; print(PySide6.__version__)"`

## Performance

### Transfer Speed
- **2×4 grid:** ~6-7 bytes/second at 150ms/frame
- **3×5 grid:** ~10-12 bytes/second at 150ms/frame

### Data Limits
- **Maximum message size:** 255 bytes (1-byte length field)
- **Recommended:** < 100 bytes for reliable transfer

### Frame Rates
- **Camera capture:** 30 fps (default)
- **Sender animation:** 2-20 fps (adjustable)

## Legacy CLI Tools

The original CLI versions are still available:

- `receiver.py` - Command-line receiver
- `sender.py` - Tkinter-based sender
- `simulate.py` - End-to-end simulation
- `visualize.py` - Grid visualization

These are useful for testing and debugging.

## Architecture

### Core Modules
- **protocol.py** - Shared encoding/decoding logic
- **widgets.py** - Custom Qt widgets for grid and camera display
- **sender_tab.py** - Sender UI and animation logic
- **receiver_tab.py** - Receiver UI and camera processing
- **main_window.py** - Main application window

### Threading
- Camera capture runs in a separate QThread
- GUI remains responsive during reception
- Proper cleanup on window close

### Styling
- GitHub-inspired dark theme
- Consistent color scheme
- Smooth transitions and hover effects

## License

MIT License - Free to use and modify

## Credits

Built with:
- **PySide6** - Qt for Python
- **OpenCV** - Computer vision
- **NumPy** - Numerical computing

## Support

For issues, questions, or contributions, please refer to the main project repository.