# Transferer - Optical Data Transfer

Send text or files from one screen to another device's camera. No network, no
pairing. Android and Windows use the same format, so any combination works.

## How it works

The sender shows a square grid of black and white cells inside a solid black
border on a white background, and loops through numbered frames until you stop it.

The receiver looks for the four corners of the black border, corrects the
perspective and reads the cells. A frame is accepted only if its CRC32 matches, so:

- rotation, tilt and mirroring are handled automatically
- frames may be missed or seen twice; the next pass fills the gaps
- you can start receiving at any time
- background clutter cannot produce wrong data

## Usage

### Android
- **Send:** type a message or tap **Choose file**, pick a grid and speed, tap
  **SEND**, and tap **STOP** once the receiver reports completion
- **Receive:** point the camera so the whole grid, border included, is visible.
  The outline turns green when frames are being read. Then **Copy** / **Share**
  text, or **Save** a file

### Windows
```bash
cd windows
pip install -r requirements.txt
python app.py          # GUI with Sender and Receiver tabs
python sender.py       # standalone sender
python receiver.py     # standalone receiver (q quit, r reset); optional camera index
```

`receiver.py` saves received files to `windows/received/`; the GUI asks where.

## Grid and speed

| Grid | Bytes per frame | At 200 ms per frame | 100 KB takes |
|---|---|---|---|
| Standard 14×14 | 13 | 65 B/s | about 26 min |
| Dense 30×30 | 101 | 505 B/s | about 3.5 min |

Text defaults to Standard and files to Dense. The receiver detects which is in use.
Times are for one pass; a missed frame is picked up on a later pass. The largest
file is 1 MB (about 35 minutes per pass on Dense).

## Protocol

```
[ID: 2] [INDEX: 2] [TOTAL: 2] [LENGTH: 1] [PAYLOAD, zero padded] [CRC32: 4]
```

A frame is 24 bytes (Standard) or 112 bytes (Dense). Numbers are big-endian.

- **ID:** low 16 bits of the CRC32 of the whole message, checked after assembly
- **INDEX / TOTAL:** chunk number and count
- **CRC32:** over everything before it

The message is `[0] [UTF-8 text]` or `[1] [NAME LENGTH] [NAME] [file bytes]`.
Received file names are reduced to a safe base name.

Bits fill the grid row by row, most significant first; black = 1. Cells are XORed
with a 16-bit LFSR pattern (seed `0xACE1`, taps `0xB400`) so that no frame is
mostly one colour.

Code: `windows/core/protocol.py` and `vision.py`; `FrameCodec.kt` and
`GridDecoder.kt` on Android. Update both sides together: older builds use a
different format.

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
- If the outline is blue (found but unreadable), move closer, hold steadier, pick a
  slower speed or use the Standard grid

## License

MIT License
