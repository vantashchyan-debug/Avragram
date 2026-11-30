"""Purple Avragram settings-row icon (replaces Swiftgram's orange bolt). Usage: make_settings_icon.py out.png"""
import sys
from PIL import Image, ImageDraw
N, S = 512, 2
n = N * S
grad = Image.new("RGBA", (n, n)); px = grad.load()
c1, c2 = (109, 40, 217), (192, 132, 252)   # bottom-left deep violet → top-right light purple
for y in range(n):
    for x in range(n):
        t = (x + (n - y)) / (2 * n)
        px[x, y] = tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3)) + (255,)
mask = Image.new("L", (n, n), 0)
ImageDraw.Draw(mask).rounded_rectangle((0, 0, n - 1, n - 1), radius=int(115 * S), fill=255)
img = Image.new("RGBA", (n, n), (0, 0, 0, 0)); img.paste(grad, (0, 0), mask)
d = ImageDraw.Draw(img)
ox, oy, sz = 96 * S, 104 * S, 320 * S
P = lambda a, b: (ox + a * sz, oy + b * sz)
d.polygon([P(0.02, 0.48), P(0.98, 0.08), P(0.80, 0.92), P(0.50, 0.68), P(0.40, 0.88), P(0.36, 0.60)], fill=(255, 255, 255, 255))
d.polygon([P(0.36, 0.60), P(0.98, 0.08), P(0.50, 0.68)], fill=(226, 212, 255, 255))
img.resize((N, N), Image.LANCZOS).save(sys.argv[1])
