# Transferer - Quick Start Guide

## What is Transferer?

Transferer is an optical data transfer system that sends data bit-by-bit using camera and screen. It displays data as a checkerboard grid of black/white squares, which can be read by a camera to reconstruct the original data.

## Project Structure

```
transfrer/
├── android/                 # Android app (2x4 grid, send + receive)
│   └── app/src/main/
│       ├── java/.../
│       │   ├── MainActivity.kt        # Home screen (Send / Receive)
│       │   ├── SendActivity.kt        # Sender screen
│       │   ├── ReceiveActivity.kt     # Camera receiver screen
│       │   ├── BitGridView.kt         # Custom grid view
│       │   ├── BitGridReceiver.kt     # Receiver state machine
│       │   ├── GridDecoder.kt         # Bit grid sampling/decoding
│       │   ├── LumaFrameExtractor.kt  # Camera frame -> grayscale
│       │   ├── ByteStabilizer.kt      # Repeated-byte smoothing
│       │   ├── DetectionOverlayView.kt# Grid highlight / manual area
│       │   └── TransferProtocol.kt    # Encoding logic
│       └── res/
│           ├── layout/
│           │   ├── activity_main.xml
│           │   ├── activity_send.xml
│           │   └── activity_receive.xml
│           └── values/
│               ├── strings.xml
│               ├── colors.xml
│               └── themes.xml
│
├── windows/                 # Windows Python apps
│   ├── app.py               # PySide6 GUI entry point
│   ├── gui/                 # GUI tabs (sender, receiver), widgets
│   ├── core/protocol.py     # Shared encoding/decoding
│   ├── receiver.py          # Standalone camera receiver
│   ├── sender.py            # Standalone PC sender (3x5 grid)
│   ├── test_protocol.py     # Protocol tests
│   ├── visualize.py         # Grid visualization
│   ├── simulate.py          # End-to-end simulation
│   └── requirements.txt     # Python dependencies
│
└── README.md               # Full documentation
```

## How It Works

### Bit Encoding
- **Black square (█)** = Bit 1
- **White square ( )** = Bit 0

### Grid Formats
- **Android (2x4)**: 2 columns × 4 rows = 8 bits per frame (1 byte)
- **PC (3x5)**: 3 columns × 5 rows = 15 bits per frame

### Protocol Format
```
[SYNC: 0xAA × 6] [START: 0x55] [LENGTH: 1 byte] [DATA: N bytes] [CHECKSUM: 1 byte]
```

## Quick Start

### 1. Test the Protocol (No Hardware Needed)

```bash
cd windows
python3 test_protocol.py
python3 simulate.py
```

Choose option 1 for quick tests, or 2 to test with custom messages.

### 2. Visualize the Grids

```bash
cd windows
python3 visualize.py
```

Shows how bytes are displayed as grids.

### 3. Run the Windows GUI

```bash
cd windows
pip install -r requirements.txt
python app.py
```

- **Sender** tab: type a message, pick a grid size, press Send
- **Receiver** tab: pick the camera, press Start, then Save the decoded text

### 4. Run the Windows Receiver (standalone)

```bash
cd windows
python receiver.py
```

**Controls:**
- Point camera at sender's screen
- Press `q` to quit
- Press `r` to reset

### 5. Run the Windows Sender (standalone, optional)

```bash
cd windows
python sender.py
```

Enter text and click SEND to display the 3x5 grid.

### 6. Build and Run the Android App

1. Open `android/` folder in Android Studio
2. Build and run on a physical device (the emulator has no real camera signal path)
3. Tap **Send** to transmit, or **Receive** to decode another screen
4. Grant the camera permission the first time you open **Receive**

## Usage Examples

### Example 1: Send "Hello" from Android

1. Open Transferer app on Android and tap **Send**
2. Type "Hello" in the input field
3. Choose a speed and tap SEND
4. The app displays each byte as a 2x4 grid (180ms per frame at Normal speed)
5. A receiver captures and decodes the data

### Example 2: Receive on Android

1. Open Transferer app and tap **Receive**
2. Grant camera access, then point it at a sender's screen
3. Wait for the status to reach "Transfer complete"
4. Copy or share the decoded message

### Example 3: Receive with Windows

1. Run `python app.py` (Receiver tab) or `python receiver.py`
2. Point webcam at the Android screen showing the grid
3. Wait for the sync and payload frames to be decoded
4. Data appears when transfer completes
5. Optionally save to file

### Example 4: Simulate Transfer

```bash
python3 simulate.py
```

Choose option 2 and enter any message to see the complete encoding/decoding process with visual grid display.

## Tips for Best Results

1. **Screen Brightness**: Set sender's screen to maximum brightness
2. **Distance**: Keep camera 20-50cm from screen
3. **Lighting**: Avoid direct glare or very dark environments
4. **Stability**: Keep both devices steady during transfer
5. **Focus**: Ensure camera is focused on the screen
6. **Speed**: Adjust transfer speed in sender if needed (slower = more reliable)

## Troubleshooting

### Receiver can't detect grid
- Increase screen brightness
- Move camera closer
- Improve lighting
- Check camera permissions

### Data corruption
- Slow down transfer speed
- Improve lighting conditions
- Keep devices more stable
- Ensure camera is focused

### "Checksum mismatch" error
- Transfer was corrupted (try again)
- Reduce transfer speed
- Improve camera quality or lighting

## Technical Details

### Bit Order
Bits are read **left to right, top to bottom**:
```
2x4 Grid:          3x5 Grid:
[bit7] [bit6]     [bit14] [bit13] [bit12]
[bit5] [bit4]     [bit11] [bit10] [bit9]
[bit3] [bit2]     [bit8]  [bit7]  [bit6]
[bit1] [bit0]     [bit5]  [bit4]  [bit3]
                  [bit2]  [bit1]  [bit0]
```

### Frame Rate
- Android: Slow 300ms / Normal 180ms (default) / Fast 120ms per frame
- Windows: Adjustable via slider (50-500ms, default 150ms)

### Data Limitations
- Maximum message size: 255 bytes (limited by 1-byte length field)
- Typical transfer speed: ~6-7 bytes/second (depending on frame rate)

## Files Reference

### Android
- `MainActivity.kt` - Home screen (Send / Receive)
- `SendActivity.kt` - Sender screen and animation logic
- `ReceiveActivity.kt` - Camera receiver screen
- `BitGridView.kt` - Custom view for rendering grid
- `BitGridReceiver.kt` - Receiver state machine
- `GridDecoder.kt` - Samples the bit grid into bytes
- `LumaFrameExtractor.kt` - Converts camera frames to grayscale
- `ByteStabilizer.kt` - Collapses repeated bytes between sync frames
- `DetectionOverlayView.kt` - Detected-area highlight and manual selection
- `TransferProtocol.kt` - Data encoding

### Windows
- `app.py` - PySide6 GUI entry point
- `gui/` - Sender/receiver tabs and shared widgets
- `core/protocol.py` - Shared encoding/decoding
- `receiver.py` - OpenCV-based camera receiver
- `sender.py` - Tkinter-based PC sender
- `test_protocol.py` - Unit tests for protocol
- `simulate.py` - End-to-end simulation
- `visualize.py` - Grid visualization tool

## License

MIT License - Free to use and modify