# Transferer - Quick Start Guide

## What is Transferer?

Transferer is an optical data transfer system that sends data bit-by-bit using camera and screen. It displays data as a checkerboard grid of black/white squares, which can be read by a camera to reconstruct the original data.

## Project Structure

```
transfrer/
├── android/                 # Android sender app (2x4 grid)
│   └── app/src/main/
│       ├── java/.../
│       │   ├── MainActivity.kt       # Main activity
│       │   ├── BitGridView.kt        # Custom grid view
│       │   └── TransferProtocol.kt   # Encoding logic
│       └── res/
│           ├── layout/activity_main.xml
│           └── values/
│               ├── strings.xml
│               └── colors.xml
│
├── windows/                 # Windows Python apps
│   ├── receiver.py          # Camera-based receiver
│   ├── sender.py            # PC sender (3x5 grid)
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

### 3. Run the Windows Receiver

```bash
cd windows
pip install -r requirements.txt
python receiver.py
```

**Controls:**
- Point camera at sender's screen
- Press `q` to quit
- Press `r` to reset

### 4. Run the Windows Sender (Optional)

```bash
cd windows
python sender.py
```

Enter text and click SEND to display the 3x5 grid.

### 5. Build and Run Android App

1. Open `android/` folder in Android Studio
2. Build and run on device/emulator
3. Enter text and tap SEND
4. Point another device's camera at the screen

## Usage Examples

### Example 1: Send "Hello" from Android

1. Open Transferer app on Android
2. Type "Hello" in the input field
3. Tap SEND
4. The app displays each byte as a 2x4 grid at 150ms intervals
5. Receiver captures and decodes the data

### Example 2: Receive with Windows

1. Run `python receiver.py`
2. Point webcam at Android screen showing the grid
3. Wait for "Sync complete" message
4. Data appears in console when transfer completes
5. Optionally save to file

### Example 3: Simulate Transfer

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
- Android: 150ms per frame (default)
- Windows: Adjustable via slider (50-500ms)

### Data Limitations
- Maximum message size: 255 bytes (limited by 1-byte length field)
- Typical transfer speed: ~6-7 bytes/second (depending on frame rate)

## Files Reference

### Android
- `MainActivity.kt` - UI and animation logic
- `BitGridView.kt` - Custom view for rendering grid
- `TransferProtocol.kt` - Data encoding

### Windows
- `receiver.py` - OpenCV-based camera receiver
- `sender.py` - Tkinter-based PC sender
- `test_protocol.py` - Unit tests for protocol
- `simulate.py` - End-to-end simulation
- `visualize.py` - Grid visualization tool

## License

MIT License - Free to use and modify