"""Draws the purple AVRAGRAM status-bar badge (replaces Swiftgram's Components/AppBadge). Usage: make_app_badge.py out.png"""
import os, sys
from PIL import Image, ImageDraw, ImageFont
FONT = os.path.join(os.path.dirname(__file__), "..", "overlay/Telegram/Telegram-iOS/Resources/avra_inter.ttf")
W, H, S = 279, 66, 4
w, h = W * S, H * S
grad = Image.new("RGBA", (w, h)); px = grad.load()
c1, c2 = (124, 58, 237), (168, 85, 247)
for x in range(w):
    t = x / (w - 1); col = tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3)) + (255,)
    for y in range(h): px[x, y] = col
mask = Image.new("L", (w, h), 0); ImageDraw.Draw(mask).rounded_rectangle((0, 0, w - 1, h - 1), radius=h // 2, fill=255)
img = Image.new("RGBA", (w, h), (0, 0, 0, 0)); img.paste(grad, (0, 0), mask); d = ImageDraw.Draw(img)
ox, oy, sz = 18 * S, 13 * S, 40 * S
P = lambda a, b: (ox + a * sz, oy + b * sz)
d.polygon([P(0.02, 0.48), P(0.98, 0.08), P(0.80, 0.92), P(0.50, 0.68), P(0.40, 0.88), P(0.36, 0.60)], fill=(255, 255, 255, 255))
d.polygon([P(0.36, 0.60), P(0.98, 0.08), P(0.50, 0.68)], fill=(225, 210, 255, 255))
def font(size):
    f = ImageFont.truetype(FONT, size); f.set_variation_by_axes([28, 650]); return f
txt, left, right = "AVRAGRAM", 68 * S, 260 * S
size = 20 * S
while True:
    bb = d.textbbox((0, 0), txt, font=font(size + 4))
    if bb[2] - bb[0] > right - left or bb[3] - bb[1] > 26 * S: break
    size += 4
f = font(size); bb = d.textbbox((0, 0), txt, font=f)
tx = left + ((right - left) - (bb[2] - bb[0])) // 2 - bb[0]; ty = (h - (bb[3] - bb[1])) // 2 - bb[1]
d.text((tx, ty), txt, font=f, fill=(255, 255, 255, 255))
img.resize((W, H), Image.LANCZOS).save(sys.argv[1])
