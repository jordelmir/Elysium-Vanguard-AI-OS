#!/usr/bin/env python3
"""Generate the original, short MEET Rides notification tones (PCM WAV, no external assets)."""
import math
import struct
import wave
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "android/app/src/main/res/raw"
RATE = 22_050
AMPLITUDE = 0.22


def tone_sequence(segments):
    samples = []
    for frequency, duration, gap in segments:
        count = int(RATE * duration)
        fade = max(1, int(RATE * 0.018))
        for index in range(count):
            envelope = min(1.0, index / fade, (count - 1 - index) / fade)
            envelope = max(0.0, envelope)
            value = AMPLITUDE * envelope * math.sin(2 * math.pi * frequency * index / RATE)
            samples.append(max(-32767, min(32767, int(value * 32767))))
        samples.extend([0] * int(RATE * gap))
    return samples


TONES = {
    "ride_dispatch.wav": [(620, 0.13, 0.045), (820, 0.19, 0.0)],
    "ride_complete.wav": [(523, 0.12, 0.025), (659, 0.12, 0.025), (784, 0.22, 0.0)],
    "ride_message.wav": [(740, 0.09, 0.07), (740, 0.09, 0.0)],
}

OUTPUT.mkdir(parents=True, exist_ok=True)
for filename, segments in TONES.items():
    samples = tone_sequence(segments)
    with wave.open(str(OUTPUT / filename), "wb") as target:
        target.setnchannels(1)
        target.setsampwidth(2)
        target.setframerate(RATE)
        target.writeframes(b"".join(struct.pack("<h", sample) for sample in samples))
