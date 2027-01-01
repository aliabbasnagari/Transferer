"""Standalone PC sender (Tkinter). Shows QR codes until STOP is pressed."""

import os
import tkinter as tk
from tkinter import filedialog, messagebox

import numpy as np

from core import vision
from core.protocol import Encoder, FRAME_MEDIUM, MAX_CONTENT_BYTES, pack_file, pack_text

FRAME_MS = 100


class Sender:
    def __init__(self, root: tk.Tk):
        self.root = root
        self.encoder = None
        self.sequence = 0
        self.frame = None
        self.picture = None
        self.timer = None

        root.title("Transferer - Sender")
        root.geometry("700x850")
        self.text = tk.Text(root, height=4, font=("Arial", 12))
        self.text.pack(fill="x", padx=10, pady=10)
        self.text.insert("1.0", "Hello from Transferer!")
        self.button = tk.Button(root, text="SEND", font=("Arial", 14, "bold"), command=self.toggle)
        self.button.pack()
        tk.Button(root, text="Send a file…", command=self.send_file).pack(pady=4)
        self.canvas = tk.Canvas(root, bg="white", highlightthickness=0)
        self.canvas.pack(fill="both", expand=True, padx=10, pady=10)
        self.canvas.bind("<Configure>", lambda _: self.draw())

    def draw(self):
        self.canvas.delete("all")
        if self.frame is None:
            return
        modules = vision.render(self.frame)
        width, height = self.canvas.winfo_width(), self.canvas.winfo_height()
        scale = max(1, min(width, height) // modules.shape[0])
        pixels = np.repeat(np.repeat(modules, scale, axis=0), scale, axis=1)
        header = f"P5 {pixels.shape[1]} {pixels.shape[0]} 255\n".encode()
        # Kept on self: Tk shows nothing once the image object is collected.
        self.picture = tk.PhotoImage(data=header + pixels.tobytes(), format="PPM")
        self.canvas.create_image(width // 2, height // 2, image=self.picture)

    def toggle(self):
        if self.encoder:
            self.stop()
        else:
            self.start(pack_text(self.text.get("1.0", "end-1c")))

    def send_file(self):
        path = filedialog.askopenfilename()
        if not path:
            return
        self.stop()
        try:
            with open(path, "rb") as handle:
                message = pack_file(os.path.basename(path), handle.read(MAX_CONTENT_BYTES + 1))
        except (OSError, ValueError) as error:
            messagebox.showwarning("Transferer", str(error))
            return
        self.start(message)

    def start(self, message: bytes):
        try:
            self.encoder = Encoder(message, FRAME_MEDIUM)
        except ValueError as error:
            messagebox.showwarning("Transferer", str(error))
            return
        self.sequence = 0
        self.button.config(text="STOP")
        self.advance()

    def stop(self):
        if self.timer:
            self.root.after_cancel(self.timer)
            self.timer = None
        self.encoder = self.frame = None
        self.button.config(text="SEND")
        self.draw()

    def advance(self):
        self.frame = self.encoder.frame(self.sequence)
        self.sequence += 1
        if self.encoder.total > 1:
            self.timer = self.root.after(FRAME_MS, self.advance)
        self.draw()


if __name__ == "__main__":
    window = tk.Tk()
    Sender(window)
    window.mainloop()
