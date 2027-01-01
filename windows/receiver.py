"""Standalone camera receiver. Press q to quit, r to reset.

Received files are written to the "received" folder next to this script.
"""

import sys
from pathlib import Path

import cv2
import numpy as np

from core import vision
from core.progress import Progress
from core.protocol import Assembler, unpack

OUTPUT = Path(__file__).parent / "received"


def deliver(message: bytes) -> None:
    try:
        name, data = unpack(message)
    except ValueError as error:
        print(f"{error}. Press r and send it again.")
        return
    if name is None:
        print(data.decode("utf-8", errors="replace"))
        return
    OUTPUT.mkdir(exist_ok=True)
    target, number = OUTPUT / name, 1
    while target.exists():  # never overwrite
        target = OUTPUT / f"{Path(name).stem} ({number}){Path(name).suffix}"
        number += 1
    target.write_bytes(data)
    print(f"Saved {len(data):,} bytes to {target}")


def main(camera_index: int = 0) -> None:
    backend = cv2.CAP_DSHOW if sys.platform == "win32" else cv2.CAP_ANY
    camera = cv2.VideoCapture(camera_index, backend)
    if not camera.isOpened():
        sys.exit(f"Cannot open camera {camera_index}")
    # Without MJPG many webcams manage only about 10 frames a second at 720p.
    camera.set(cv2.CAP_PROP_FOURCC, cv2.VideoWriter_fourcc(*"MJPG"))
    camera.set(cv2.CAP_PROP_FRAME_WIDTH, 1280)
    camera.set(cv2.CAP_PROP_FRAME_HEIGHT, 720)
    camera.set(cv2.CAP_PROP_FPS, 30)

    assembler, progress = Assembler(), Progress()
    printed = False
    try:
        while True:
            ok, image = camera.read()
            if not ok:
                break
            found = vision.decode(cv2.cvtColor(image, cv2.COLOR_BGR2GRAY))
            if found:
                cv2.polylines(image, [found.corners.astype(np.int32)], True, (0, 255, 0), 3)
                if found.frame and assembler.add(found.frame):
                    progress.update(assembler)

            if assembler.complete:
                status = "Done: " + progress.summary(assembler)
                if not printed:
                    print(progress.summary(assembler))
                    deliver(assembler.data)
                    printed = True
            elif assembler.total:
                # OpenCV's font has no bullet character.
                status = progress.describe(assembler).replace("•", "|")
            else:
                status = "Waiting for signal"
            cv2.putText(image, status, (10, 40), cv2.FONT_HERSHEY_SIMPLEX, 1, (0, 255, 0), 2)
            cv2.imshow("Transferer Receiver", image)

            key = cv2.waitKey(1) & 0xFF
            if key == ord("q"):
                break
            if key == ord("r"):
                assembler.reset()
                progress.reset()
                printed = False
    finally:
        camera.release()
        cv2.destroyAllWindows()


if __name__ == "__main__":
    main(int(sys.argv[1]) if len(sys.argv) > 1 else 0)
