"""Makes the shop's new order ring: python3 design/ring.py"""
import math, struct, wave
RATE = 22050
NOTES = [(0, 880), (.16, 1108.7), (.32, 1318.5), (.8, 880), (.96, 1108.7), (1.12, 1318.5)]
def at(t):
    return sum(math.exp(-5 * (t - s)) * min(1, (t - s) * 200) * (math.sin(2 * math.pi * f * (t - s)) + .35 * math.sin(4 * math.pi * f * (t - s)))
               for s, f in NOTES if t >= s)
raw = [at(k / RATE) for k in range(int(RATE * 1.9))]
top = max(map(abs, raw))
with wave.open('android/core/src/main/assets/ring.wav', 'wb') as out:
    out.setparams((1, 2, RATE, 0, 'NONE', ''))
    out.writeframes(b''.join(struct.pack('<h', int(v / top * 30000)) for v in raw))
