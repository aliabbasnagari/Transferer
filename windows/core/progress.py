"""Speed and time-left figures for a transfer in progress."""

import time


class Progress:
    def __init__(self):
        self.reset()

    def reset(self):
        self._started = None
        self._first = 0
        self.seconds = 0.0
        self.rate = 0.0  # bytes per second

    def update(self, assembler) -> None:
        """Call after every frame that added something."""
        now = time.monotonic()
        if self._started is None or assembler.received < self._first:
            self._started, self._first = now, assembler.received
        self.seconds = now - self._started
        if self.seconds > 0:
            self.rate = (assembler.received - self._first) * assembler.block_size / self.seconds

    def describe(self, assembler) -> str:
        percent = assembler.received * 100 // assembler.total
        text = f"Receiving {percent}%"
        if self.rate > 0:
            left = (assembler.total - assembler.received) * assembler.block_size / self.rate
            text += f"  •  {self.rate / 1024:.1f} KB/s  •  {int(left) + 1} s left"
        return text

    def summary(self, assembler) -> str:
        size = len(assembler.data)
        if self.seconds <= 0:
            return f"{size} bytes received" if size < 1024 else f"{size / 1024:.1f} KB received"
        return (f"{size / 1024:.1f} KB in {self.seconds:.1f} s "
                f"({size / 1024 / self.seconds:.1f} KB/s)")
