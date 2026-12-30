"""Standalone PC sender (Tkinter). Loops over the frames until STOP is pressed."""

import tkinter as tk
from tkinter import messagebox

from core import vision
from core.protocol import encode_frames

FRAME_MS = 200


class Sender:
    def __init__(self, root: tk.Tk):
        self.root = root
        self.frames = []
        self.index = 0
        self.timer = None

        root.title("Transferer - Sender")
        root.geometry("700x850")
        self.text = tk.Text(root, height=4, font=("Arial", 12))
        self.text.pack(fill="x", padx=10, pady=10)
        self.text.insert("1.0", "Hello from Transferer!")
        self.button = tk.Button(root, text="SEND", font=("Arial", 14, "bold"), command=self.toggle)
        self.button.pack()
        self.canvas = tk.Canvas(root, bg="white", highlightthickness=0)
        self.canvas.pack(fill="both", expand=True, padx=10, pady=10)
        self.canvas.bind("<Configure>", lambda _: self.draw())

    def draw(self):
        cells = vision.render(self.frames[self.index] if self.timer else None, cell=1)
        count = cells.shape[0]
        size = min(self.canvas.winfo_width(), self.canvas.winfo_height()) // count
        left = (self.canvas.winfo_width() - size * count) // 2
        top = (self.canvas.winfo_height() - size * count) // 2
        self.canvas.delete("all")
        for y in range(count):
            for x in range(count):
                if cells[y, x] == 0:
                    self.canvas.create_rectangle(
                        left + x * size, top + y * size,
                        left + (x + 1) * size, top + (y + 1) * size,
                        fill="black", width=0,
                    )

    def toggle(self):
        if self.timer:
            self.root.after_cancel(self.timer)
            self.timer = None
            self.button.config(text="SEND")
            self.draw()
            return
        try:
            self.frames = encode_frames(self.text.get("1.0", "end-1c").encode("utf-8"))
        except ValueError as error:
            messagebox.showwarning("Transferer", str(error))
            return
        self.index = -1
        self.button.config(text="STOP")
        self.advance()

    def advance(self):
        self.index = (self.index + 1) % len(self.frames)
        self.timer = self.root.after(FRAME_MS, self.advance)
        self.draw()


if __name__ == "__main__":
    window = tk.Tk()
    Sender(window)
    window.mainloop()
