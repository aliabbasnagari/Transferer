# Transferer - Optical Data Transfer

Bit-by-bit data transfer using camera and screen.

## How It Works

Transferer sends data by displaying a grid of black/white squares (bits) on one device's screen, which is then read by another device's camera.

- **Black square** = Bit 1
- **White square** = Bit 0

## Components

### Android App (Sender)
- **Grid Size:** 2×4 (2 columns, 4 rows = 8 bits per frame)
- Displays data as animated checkerboard pattern
- Each frame represents one byte of data

### Windows App
- **Receiver:** Uses OpenCV to capture camera feed and decode the grid
- **Sender:** Optional PC sender with 3×5 grid (15 bits per frame)

## Protocol

```
[SYNC: 0xAA × 6] [START: 0x55] [LENGTH: 1 byte] [DATA: N bytes] [CHECKSUM: 1 byte]
```

- **SYNC (6 bytes):** 0xAA repeated for synchronization
- **START (1 byte):** 0x55 delimiter marking start of data
- **LENGTH (1 byte):** Number of data bytes to follow
- **DATA (N bytes):** The actual payload
- **CHECKSUM (1 byte):** Sum of all data bytes (mod 256)

## Usage

### Android Sender
1. Open the Transferer app
2. Enter text in the input field
3. Tap "SEND"
4. Point a camera at the screen to receive the data

### Windows Receiver
```bash
cd windows
pip install -r requirements.txt
python receiver.py
```

- Point camera at the sender's screen
- Press 'q' to quit, 'r' to reset

### Windows Sender (Optional)
```bash
cd windows
python sender.py
```

- Enter text and click SEND
- Point another device's camera at the screen

## Requirements

### Android
- Android 8.0+ (API 26)
- No special permissions required

### Windows
- Python 3.8+
- opencv-python
- numpy
- Webcam or camera device

## Grid Layout

Bits are read row by row, left to right, top to bottom:

**2×4 Grid (Android):**
```
[bit7] [bit6]
[bit5] [bit4]
[bit3] [bit2]
[bit1] [bit0]
```

**3×5 Grid (PC):**
```
[bit14] [bit13] [bit12]
[bit11] [bit10] [bit9]
[bit8]  [bit7]  [bit6]
[bit5]  [bit4]  [bit3]
[bit2]  [bit1]  [bit0]
```

## Tips for Best Results

1. **Brightness:** Increase screen brightness on sender
2. **Distance:** Keep camera 20-50cm from screen
3. **Lighting:** Avoid direct glare or very dark environments
4. **Stability:** Keep both devices steady during transfer
5. **Focus:** Ensure camera is focused on the screen

## License

MIT License