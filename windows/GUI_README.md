# Transferer GUI (PySide6)

```bash
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
python app.py
```

- **Sender:** enter text or **Choose file**, pick the grid and frame delay, press **SEND**; press **STOP** once
  the receiver is done
- **Receiver:** pick a camera, press **START**, point it at the grid, then **Save**

Tests: `python test_protocol.py` and `python test_gui.py`.
The frame format is described in [the main README](../README.md).
