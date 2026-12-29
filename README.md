# Transferer - Optical Data Transfer

Bit-by-bit data transfer using camera and screen.

## How It Works

Transferer sends data by displaying a grid of black/white squares (bits) on one device's screen, which is then read by another device's camera.

- **Black square** = Bit 1
- **White square** = Bit 0

## Components

### Android App (Send + Receive)
- **Grid Size:** 2×4 (2 columns, 4 rows = 8 bits per frame)
- Home screen offers two entry points: **Send** and **Receive**
- **Send:** shows the bit grid full-screen, with speed (Slow / Normal / Fast),
  max-brightness toggle, progress and a live byte counter
- **Receive:** live camera preview with automatic grid detection, torch,
  lens flip, orientation cycling (upright / 90° / 180° / 270°), manual area
  selection, and copy / share actions for the decoded message

### Windows App
- **GUI (`app.py`):** PySide6 app with sender and receiver tabs; the receiver
  captures the camera feed, detects the grid and decodes it with OpenCV
- **Standalone scripts:** `receiver.py` (OpenCV receiver) and `sender.py`
  (PC sender with 3×5 grid) for quick terminal-based use

## Protocol

```
[SYNC: 0xAA × 6] [START: 0x55] [LENGTH: 1 byte] [DATA: N bytes] [CHECKSUM: 1 byte]
```

- **SYNC (6 bytes):** 0xAA repeated for synchronization
- **START (1 byte):** 0x55 delimiter marking start of data
- **LENGTH (1 byte):** Number of data bytes to follow
- **DATA (N bytes):** The actual payload
- **CHECKSUM (1 byte):** Sum of all data bytes (mod 256)

The 1-byte length field caps a message at **255 bytes**.

## Usage

### Android — Send
1. Open the Transferer app and tap **Send**
2. Type a message; the byte count updates as you type
3. Pick a speed (Slow 300ms / Normal 180ms / Fast 120ms per frame) and
   optionally enable **Max brightness**
4. Tap **SEND** — the grid starts blinking on screen
5. Tap **STOP** to end the transmission early

### Android — Receive
1. Open the Transferer app and tap **Receive**
2. Grant camera access when prompted
3. Point the camera at a sender's screen; the detected area is highlighted
4. Use **Torch**, **Flip camera** or **Rotate grid** if the signal is not locking on
5. Use **Select area** and drag on the preview to decode a fixed region
6. When complete, **Copy** or **Share** the message, or tap **Scan again**

### Windows GUI
```bash
cd windows
pip install -r requirements.txt
python app.py
```

- **Sender** tab: enter text, pick the grid size (2×4 or 3×5) and frame delay
  (50–500ms), then press **SEND**
- **Receiver** tab: pick the camera, press **START**, then **Save** the result

### Windows Receiver (standalone)
```bash
cd windows
python receiver.py
```

- Point camera at the sender's screen
- Press 'q' to quit, 'r' to reset

### Windows Sender (standalone, optional)
```bash
cd windows
python sender.py
```

- Enter text and click SEND
- Point another device's camera at the screen

## Build the Android app

With Android Studio: open the `android/` folder and run `app`.

From a terminal (requires a JDK 17+ and the Android SDK):

```bash
cd android
./gradlew.bat :app:assembleDebug   # Windows
./gradlew :app:assembleDebug       # Linux/macOS
```

The debug APK lands in `android/app/build/outputs/apk/debug/app-debug.apk`.
Unit tests (pure-JVM, no device needed):

```bash
./gradlew :app:testDebugUnitTest
```

## Requirements

### Android
- Android 8.0+ (API 26)
- Camera permission (only requested when opening **Receive**)

### Windows
- Python 3.8+
- opencv-python
- numpy
- PySide6 (GUI only)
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