# Transferer - Optical Data Transfer

Send text or files from one screen to another device's camera. No network, no
pairing. Android and Windows use the same format, so any combination works.

## How it works

The sender shows an animated stream of QR codes built with a **fountain code**:
the first codes carry the file's blocks, and every later code carries a mix of
them. Any large enough set of codes rebuilds the file, so:

- a missed code costs only the time it took to show; there is no waiting for it
  to come round again
- you can start receiving at any time
- rotation, tilt and mirroring do not matter
- other QR codes in view are ignored

Data is compressed first when that makes it smaller. This helps text, CSV and
logs a lot, and JPG, ZIP or PDF files very little.

## Usage

### Android
- **Send:** type a message or tap **Choose file**, pick a code size and speed,
  tap **SEND**, and tap **STOP** once the receiver reports completion
- **Receive:** point the camera so the whole code is visible. The outline turns
  green when codes are being read. Then **Copy** / **Share** text, or **Save** a
  file

### Windows
```bash
cd windows
pip install -r requirements.txt
python app.py          # GUI with Sender and Receiver tabs
python sender.py       # standalone sender
python receiver.py     # standalone receiver (q quit, r reset); optional camera index
```

`receiver.py` saves received files to `windows/received/`; the GUI asks where.

## Code size and speed

| Code size | File bytes per code | At 10 codes a second, none missed |
|---|---|---|
| Small (QR version 10) | 233 | 2.3 KB/s |
| Medium (QR version 20) | 833 | 8 KB/s |
| Large (QR version 25) | 1,243 | 12 KB/s |

These are the rates the format allows; what you get depends on the screen and
camera, and the receiver shows the measured rate. Start with **Medium** and
**Normal**, then try **Large** and **Fast**. The largest file is 1 MB.

## Protocol

Each QR code (byte mode, error correction level L) holds, big-endian:

```
[0xF4] [MESSAGE CRC32: 4] [MESSAGE LENGTH: 4] [SEQUENCE: 4] [BLOCK] [FRAME CRC32: 4]
```

The message is cut into `K = ceil(length / block size)` blocks, the last zero
padded. Code number `SEQUENCE < K` carries that block. A later one carries the XOR
of the blocks picked by a K-bit mask, made with splitmix64 seeded with
`CRC32 << 32 | SEQUENCE`. The receiver solves for the blocks by Gaussian
elimination.

The message is `[0] [body]` or `[1] [zlib body]`, and the body is
`[0] [UTF-8 text]` or `[1] [NAME LENGTH] [NAME] [file bytes]`. Received file
names are reduced to a safe base name.

Code: `windows/core/protocol.py` and `vision.py`; `FrameCodec.kt`, `QrView.kt`
and `QrReader.kt` on Android. QR codes are read with
[zxing-cpp](https://github.com/zxing-cpp/zxing-cpp) and drawn with zxing-cpp
(Windows) or [ZXing](https://github.com/zxing/zxing) (Android). Update both sides
together: older builds use a different format.

## Build and test

```bash
cd android
./gradlew.bat :app:testDebugUnitTest :app:assembleDebug   # needs JDK 17+ and the Android SDK
./gradlew.bat :app:connectedDebugAndroidTest              # needs a phone or emulator
cd ../windows
python test_protocol.py
python test_gui.py
```

The APK lands in `android/app/build/outputs/apk/debug/app-debug.apk`.
Requirements: Android 8.0+ (API 26); Python 3.9+ with the packages in
`windows/requirements.txt`.

## Tips

- Fit the whole code and some white around it in view, as large as you can
- Raise the sender's brightness and avoid glare
- If the outline stays blue (found but unreadable) or the rate is low, move
  closer, hold steadier, or pick a smaller code size or slower speed

## License

MIT License
