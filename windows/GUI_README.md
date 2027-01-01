# Transferer GUI (PySide6)

```bash
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
python app.py
```

- **Sender:** enter text or **Choose file**, pick the code size and frame time, press
  **SEND**; press **STOP** once the receiver is done. The frame time can be changed
  while sending
- **Receiver:** pick a camera, press **START**, point it at the code, then **Save**

Tests: `python test_protocol.py` and `python test_gui.py`.
The format is described in [the main README](../README.md).
