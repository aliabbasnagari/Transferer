import tkinter as tk
from tkinter import ttk, messagebox
import time
import sys


class TransfererSender:
    def __init__(self, root):
        self.root = root
        self.root.title("Transferer - Optical Data Sender")
        self.root.geometry("800x600")
        self.root.configure(bg='black')

        self.cols = 3
        self.rows = 5
        self.is_sending = False
        self.animation_id = None

        self.setup_ui()

    def setup_ui(self):
        title_label = tk.Label(
            self.root,
            text="Transferer - PC Sender (3x5 Grid)",
            font=('Arial', 20, 'bold'),
            fg='white',
            bg='black'
        )
        title_label.pack(pady=10)

        input_frame = tk.Frame(self.root, bg='black')
        input_frame.pack(pady=10, padx=20, fill='x')

        tk.Label(
            input_frame,
            text="Enter text to send:",
            font=('Arial', 12),
            fg='white',
            bg='black'
        ).pack(anchor='w')

        self.text_input = tk.Text(
            input_frame,
            height=4,
            font=('Arial', 11),
            bg='white',
            fg='black'
        )
        self.text_input.pack(pady=5, fill='x')
        self.text_input.insert('1.0', "Hello from Transferer!")

        button_frame = tk.Frame(self.root, bg='black')
        button_frame.pack(pady=10)

        self.send_button = tk.Button(
            button_frame,
            text="SEND",
            font=('Arial', 14, 'bold'),
            bg='white',
            fg='black',
            padx=30,
            pady=10,
            command=self.toggle_sending
        )
        self.send_button.pack(side='left', padx=5)

        self.speed_label = tk.Label(
            button_frame,
            text="Speed:",
            font=('Arial', 10),
            fg='white',
            bg='black'
        )
        self.speed_label.pack(side='left', padx=(20, 5))

        self.speed_var = tk.IntVar(value=150)
        speed_slider = tk.Scale(
            button_frame,
            from_=50,
            to=500,
            orient='horizontal',
            variable=self.speed_var,
            bg='black',
            fg='white',
            troughcolor='gray',
            showvalue=True,
            length=150
        )
        speed_slider.pack(side='left')

        self.canvas = tk.Canvas(
            self.root,
            bg='black',
            highlightthickness=0
        )
        self.canvas.pack(fill='both', expand=True, padx=20, pady=10)

        self.status_label = tk.Label(
            self.root,
            text="Ready to send",
            font=('Arial', 10),
            fg='gray',
            bg='black'
        )
        self.status_label.pack(pady=5)

        self.canvas.bind('<Configure>', self.on_canvas_resize)

    def on_canvas_resize(self, event):
        self.draw_grid()

    def draw_grid(self, bits=None):
        self.canvas.delete("all")

        canvas_width = self.canvas.winfo_width()
        canvas_height = self.canvas.winfo_height()

        if canvas_width <= 1 or canvas_height <= 1:
            return

        padding = 40
        available_width = canvas_width - 2 * padding
        available_height = canvas_height - 2 * padding

        cell_size = min(
            available_width / self.cols,
            available_height / self.rows
        )

        grid_width = cell_size * self.cols
        grid_height = cell_size * self.rows

        start_x = (canvas_width - grid_width) / 2
        start_y = (canvas_height - grid_height) / 2

        if bits is None:
            bits = [0] * (self.cols * self.rows)

        for row in range(self.rows):
            for col in range(self.cols):
                x1 = start_x + col * cell_size
                y1 = start_y + row * cell_size
                x2 = x1 + cell_size
                y2 = y1 + cell_size

                bit_index = row * self.cols + col
                is_black = bits[bit_index] if bit_index < len(bits) else False

                color = 'black' if is_black else 'white'

                self.canvas.create_rectangle(
                    x1, y1, x2, y2,
                    fill=color,
                    outline='gray',
                    width=2
                )

        self.canvas.create_rectangle(
            start_x, start_y,
            start_x + grid_width, start_y + grid_height,
            outline='white',
            width=4
        )

    def text_to_bits(self, text: str) -> list:
        data = text.encode('utf-8')
        bits = []

        for byte in data:
            for i in range(7, -1, -1):
                bits.append((byte >> i) & 1)

        return bits

    def encode_message(self, text: str) -> list:
        SYNC_BYTE = 0b10101010
        START_DELIMITER = 0b01010101

        data = text.encode('utf-8')
        length = len(data)
        checksum = sum(data) & 0xFF

        packet = [length] + list(data) + [checksum]

        frame = [SYNC_BYTE] * 6 + [START_DELIMITER] + packet

        bits = []
        for byte in frame:
            for i in range(7, -1, -1):
                bits.append((byte >> i) & 1)

        return bits

    def toggle_sending(self):
        if self.is_sending:
            self.stop_sending()
        else:
            self.start_sending()

    def start_sending(self):
        text = self.text_input.get('1.0', 'end-1c').strip()

        if not text:
            messagebox.showwarning("Warning", "Please enter text to send")
            return

        self.is_sending = True
        self.send_button.config(text="STOP")
        self.text_input.config(state='disabled')

        self.all_bits = self.encode_message(text)
        self.current_bit_index = 0

        self.animate()

    def stop_sending(self):
        self.is_sending = False
        self.send_button.config(text="SEND")
        self.text_input.config(state='normal')

        if self.animation_id:
            self.root.after_cancel(self.animation_id)
            self.animation_id = None

        self.draw_grid()
        self.status_label.config(text="Transfer complete!")

    def animate(self):
        if not self.is_sending:
            return

        bits_per_frame = self.cols * self.rows
        current_frame_bits = []

        for i in range(bits_per_frame):
            bit_index = self.current_bit_index + i
            if bit_index < len(self.all_bits):
                current_frame_bits.append(self.all_bits[bit_index])
            else:
                current_frame_bits.append(0)

        self.draw_grid(current_frame_bits)

        total_frames = (len(self.all_bits) + bits_per_frame - 1) // bits_per_frame
        current_frame = self.current_bit_index // bits_per_frame + 1
        progress = (current_frame / total_frames) * 100

        self.status_label.config(
            text=f"Sending: {progress:.1f}% (Frame {current_frame}/{total_frames})"
        )

        self.current_bit_index += bits_per_frame

        if self.current_bit_index >= len(self.all_bits):
            self.stop_sending()
            return

        delay = self.speed_var.get()
        self.animation_id = self.root.after(delay, self.animate)


def main():
    root = tk.Tk()
    app = TransfererSender(root)
    root.mainloop()


if __name__ == "__main__":
    main()