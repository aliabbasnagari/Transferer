# Transferer - Optical Data Transfer

Send text from one screen to another device's camera. No network, no pairing.
Android and Windows use the same format, so any combination works.

## How it works

The sender shows a **14×14 grid** of black and white squares inside a solid black
border on a white background, and loops through numbered frames until you stop it.

The receiver looks for the four corners of the black border, corrects the
perspective and reads the cells. A frame is accepted only if its CRC32 matches, so:

- rotation, tilt and mirroring are handled automatically
- frames may be missed or seen twice; the next pass fills the gaps
- you can start receiving at any time
- background clutter cannot produce wrong data

## Usage

### Android
- **Send:** type a message, pick a speed (350 / 200 / 130 ms per frame), tap
  **SEND**, and tap **STOP** once the receiver reports completion
- **Receive:** point the camera so the whole grid, border included, is visible.
  The outline turns green when frames are being read. Then **Copy** or **Share**

### Windows
```bash
cd windows
pip install -r requirements.txt
python app.py          # GUI with Sender and Receiver tabs
python sender.py       # standalone sender
python receiver.py     # standalone receiver (q quit, r reset); optional camera index
```

## Protocol

Each frame is 24 bytes:

```
[ID: 1] [INDEX: 1] [TOTAL: 1] [LENGTH: 1] [PAYLOAD: 16, zero padded] [CRC32: 4]
```

- **ID:** low byte of the CRC32 of the whole message, checked again after assembly
- **INDEX / TOTAL:** chunk number and count (up to 255)
- **CRC32:** over the first 20 bytes, big-endian

Bits fill the grid row by row, most significant first; black = 1. The 196 cells are
XORed with a 16-bit LFSR pattern (seed `0xACE1`, taps `0xB400`) so that no frame is
mostly one colour. The maximum message is **4080 bytes**; at 200 ms per frame the
throughput is about 80 bytes per second.

Code: `windows/core/protocol.py` and `vision.py`; `FrameCodec.kt` and
`GridDecoder.kt` on Android.

Version 2 is not compatible with the earlier 2×4 / 3×5 format: update both sides.

## Build and test

```bash
cd android
./gradlew.bat :app:testDebugUnitTest :app:assembleDebug   # needs JDK 17+ and the Android SDK
cd ../windows
python test_protocol.py
```

The APK lands in `android/app/build/outputs/apk/debug/app-debug.apk`.
Requirements: Android 8.0+ (API 26); Python 3.8+ with the packages in
`windows/requirements.txt`.

## Tips

- Fit the whole grid and some white around it in view; fill about half the picture
- Raise the sender's brightness and avoid glare
- If the outline is blue (found but unreadable), move closer, hold steadier or
  pick a slower speed

## License

MIT License
