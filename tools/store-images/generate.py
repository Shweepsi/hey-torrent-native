#!/usr/bin/env python3
"""Images inventées des captures pour les stores (affiches, fonds, portraits).

Titres et dessins fictifs, faits ici : aucune affiche réelle, aucun appel réseau.
Écrit les JPEG dans les ressources de test Android et iOS :

    python3 tools/store-images/generate.py

Demande Pillow (`pip install pillow`).
"""

import math
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
OUTPUTS = [
    ROOT / "android/app/src/test/resources/store",
    ROOT / "ios/HeyWatchlistTests/StoreImages",
]
SERIF_BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf"
SANS = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
SANS_BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

# Même ordre que SampleData.kt (identifiants 1 à 10).
TITLES = [
    "Les Veilleurs du phare",
    "Neige sur Valparaíso",
    "La Ligne bleue",
    "Orages d'été",
    "Le Dernier Quai",
    "Station Méridienne",
    "Comme un battement d'ailes",
    "Les Cartographes",
    "Minuit à Tanger",
    "Le Jardin des machines",
]
SS = 2  # suréchantillonnage, pour des bords lisses


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def gradient(img, top, bottom, y0=0.0, y1=1.0):
    w, h = img.size
    d = ImageDraw.Draw(img)
    for y in range(int(h * y0), int(h * y1)):
        t = (y - h * y0) / max(1, h * (y1 - y0))
        d.line([(0, y), (w, y)], fill=lerp(top, bottom, t))


def glow(img, cx, cy, r, color, strength=200):
    w, h = img.size
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=color + (strength,))
    layer = layer.filter(ImageFilter.GaussianBlur(r * 0.6))
    img.alpha_composite(layer)


def scene(n, w, h, rnd):
    """Dessin de l'affiche n (1 à 10), sans texte."""
    img = Image.new("RGBA", (w, h))
    d = ImageDraw.Draw(img)
    if n == 1:  # phare dans la nuit
        gradient(img, (10, 22, 48), (34, 66, 104))
        for _ in range(90):
            x, y = rnd.random() * w, rnd.random() * h * 0.6
            d.ellipse([x, y, x + 3 * SS, y + 3 * SS], fill=(230, 236, 255))
        beam = Image.new("RGBA", img.size, (0, 0, 0, 0))
        ImageDraw.Draw(beam).polygon([(w * 0.62, h * 0.42), (-w * 0.2, h * 0.22), (-w * 0.2, h * 0.42)], fill=(255, 230, 160, 90))
        img.alpha_composite(beam.filter(ImageFilter.GaussianBlur(8 * SS)))
        d = ImageDraw.Draw(img)
        d.polygon([(w * 0.58, h * 0.45), (w * 0.66, h * 0.45), (w * 0.69, h * 0.78), (w * 0.55, h * 0.78)], fill=(236, 232, 220))
        for k in range(3):
            y = h * (0.52 + k * 0.08)
            d.rectangle([w * 0.56, y, w * 0.68, y + h * 0.03], fill=(178, 40, 44))
        d.rectangle([w * 0.585, h * 0.40, w * 0.655, h * 0.45], fill=(255, 220, 120))
        glow(img, w * 0.62, h * 0.42, w * 0.08, (255, 220, 140))
        d = ImageDraw.Draw(img)
        d.polygon([(0, h * 0.8), (w * 0.4, h * 0.74), (w, h * 0.79), (w, h), (0, h)], fill=(8, 14, 26))
    elif n == 2:  # neige sur des collines colorées
        gradient(img, (196, 214, 232), (238, 226, 222))
        colors = [(214, 86, 74), (240, 180, 70), (70, 140, 180), (120, 170, 110), (230, 130, 160), (250, 240, 220)]
        for row in range(4):
            base = h * (0.5 + row * 0.12)
            for i in range(9):
                x = (i + (row % 2) * 0.5) * w / 7 - w * 0.08
                bw, bh = w * 0.12, h * (0.07 + rnd.random() * 0.05)
                d.rectangle([x, base - bh, x + bw, base + h * 0.12], fill=colors[rnd.randrange(len(colors))])
                d.rectangle([x + bw * 0.3, base - bh * 0.6, x + bw * 0.55, base - bh * 0.3], fill=(60, 60, 80))
        for _ in range(260):
            x, y, r = rnd.random() * w, rnd.random() * h, (1 + rnd.random() * 3) * SS
            d.ellipse([x, y, x + r, y + r], fill=(255, 255, 255))
    elif n == 3:  # ligne bleue, frontière
        gradient(img, (14, 18, 28), (40, 50, 70))
        glow(img, w * 0.5, h * 0.5, w * 0.6, (40, 110, 230), 120)
        d = ImageDraw.Draw(img)
        d.rectangle([0, h * 0.495, w, h * 0.51], fill=(80, 170, 255))
        glow(img, w * 0.5, h * 0.5, w * 0.2, (90, 180, 255), 160)
        d = ImageDraw.Draw(img)
        cx, top = w * 0.5, h * 0.3
        d.ellipse([cx - w * 0.05, top, cx + w * 0.05, top + w * 0.1], fill=(6, 8, 14))
        d.polygon([(cx - w * 0.12, h * 0.495), (cx - w * 0.07, top + w * 0.1), (cx + w * 0.07, top + w * 0.1), (cx + w * 0.12, h * 0.495)], fill=(6, 8, 14))
        d.polygon([(cx - w * 0.12, h * 0.51), (cx + w * 0.12, h * 0.51), (cx + w * 0.3, h * 0.75), (cx - w * 0.3, h * 0.75)], fill=(30, 60, 110))
    elif n == 4:  # orage sur les blés
        gradient(img, (52, 56, 78), (150, 140, 130), 0, 0.62)
        gradient(img, (232, 182, 70), (150, 96, 30), 0.62, 1)
        for _ in range(14):
            x, y, r = rnd.random() * w, rnd.random() * h * 0.3, w * (0.15 + rnd.random() * 0.2)
            d.ellipse([x - r, y - r * 0.5, x + r, y + r * 0.5], fill=(36, 38, 56))
        img = img.filter(ImageFilter.GaussianBlur(2 * SS))
        d = ImageDraw.Draw(img)
        pts, x, y = [], w * 0.58, h * 0.18
        while y < h * 0.62:
            pts.append((x, y))
            x += (rnd.random() - 0.5) * w * 0.12
            y += h * 0.05
        d.line(pts, fill=(255, 250, 220), width=4 * SS)
        glow(img, pts[0][0], h * 0.3, w * 0.15, (255, 240, 200), 90)
        d = ImageDraw.Draw(img)
        for _ in range(500):
            x, y = rnd.random() * w, h * (0.62 + rnd.random() * 0.38)
            d.line([(x, y), (x + rnd.random() * 6 * SS, y - 18 * SS)], fill=(250, 210, 110), width=SS)
    elif n == 5:  # quai de gare au couchant
        gradient(img, (250, 120, 70), (60, 30, 70))
        glow(img, w * 0.5, h * 0.48, w * 0.22, (255, 210, 120), 230)
        d = ImageDraw.Draw(img)
        vx, vy = w * 0.5, h * 0.5
        d.polygon([(vx, vy), (w * 1.1, h), (w * 0.62, h)], fill=(40, 20, 40))
        d.polygon([(vx, vy), (-w * 0.1, h), (w * 0.38, h)], fill=(30, 16, 34))
        for k in range(8):
            t = (k + 1) / 9
            x = vx + (w * 0.32 - vx) * t
            y = vy + (h - vy) * t
            d.rectangle([x - 3 * SS * t * 3, y - h * 0.3 * t, x + 3 * SS * t * 3, y], fill=(24, 12, 28))
        d.line([(vx, vy), (w * 0.52, h)], fill=(255, 200, 150), width=2 * SS)
        d.line([(vx, vy), (w * 0.47, h)], fill=(255, 200, 150), width=2 * SS)
    elif n == 6:  # station en orbite
        gradient(img, (4, 6, 20), (20, 16, 48))
        for _ in range(160):
            x, y, r = rnd.random() * w, rnd.random() * h, rnd.random() * 2.5 * SS
            d.ellipse([x, y, x + r, y + r], fill=(220, 220, 255))
        glow(img, w * 0.5, h * 1.05, w * 0.75, (60, 140, 255), 150)
        d = ImageDraw.Draw(img)
        d.ellipse([-w * 0.3, h * 0.78, w * 1.3, h * 1.5], fill=(20, 60, 130))
        cx, cy, r = w * 0.5, h * 0.42, w * 0.3
        d.ellipse([cx - r, cy - r * 0.35, cx + r, cy + r * 0.35], outline=(210, 216, 230), width=10 * SS)
        d.rectangle([cx - w * 0.02, cy - r * 0.35, cx + w * 0.02, cy + r * 0.35], fill=(190, 196, 210))
        d.ellipse([cx - w * 0.06, cy - w * 0.06, cx + w * 0.06, cy + w * 0.06], fill=(230, 232, 240))
        glow(img, cx, cy, w * 0.05, (255, 200, 120), 160)
    elif n == 7:  # battement d'ailes
        gradient(img, (250, 214, 200), (190, 200, 240))
        glow(img, w * 0.3, h * 0.3, w * 0.3, (255, 240, 220), 200)
        d = ImageDraw.Draw(img)
        for k in range(9):
            x, y, s = w * (0.2 + rnd.random() * 0.6), h * (0.2 + rnd.random() * 0.5), w * (0.03 + rnd.random() * 0.05)
            d.arc([x - s, y - s * 0.5, x, y + s * 0.5], 200, 340, fill=(60, 50, 80), width=3 * SS)
            d.arc([x, y - s * 0.5, x + s, y + s * 0.5], 200, 340, fill=(60, 50, 80), width=3 * SS)
        d.polygon([(0, h * 0.85), (w * 0.5, h * 0.8), (w, h * 0.86), (w, h), (0, h)], fill=(120, 110, 150))
    elif n == 8:  # carte et boussole
        gradient(img, (226, 206, 168), (176, 146, 104))
        for _ in range(5):
            pts = [(rnd.random() * w, rnd.random() * h) for _ in range(6)]
            d.line(pts, fill=(130, 96, 60), width=2 * SS)
        for k in range(1, 6):
            d.line([(0, h * k / 6), (w, h * k / 6)], fill=(160, 126, 86), width=SS)
            d.line([(w * k / 6, 0), (w * k / 6, h)], fill=(160, 126, 86), width=SS)
        cx, cy, r = w * 0.5, h * 0.42, w * 0.26
        d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=(80, 50, 30), width=5 * SS)
        d.polygon([(cx, cy - r * 0.9), (cx + r * 0.12, cy), (cx, cy + r * 0.9), (cx - r * 0.12, cy)], fill=(160, 40, 30))
        d.polygon([(cx - r * 0.9, cy), (cx, cy - r * 0.12), (cx + r * 0.9, cy), (cx, cy + r * 0.12)], fill=(70, 46, 30))
    elif n == 9:  # minuit à Tanger
        gradient(img, (10, 16, 60), (40, 30, 90))
        d.ellipse([w * 0.6, h * 0.1, w * 0.8, h * 0.1 + w * 0.2], fill=(250, 236, 190))
        d.ellipse([w * 0.65, h * 0.09, w * 0.85, h * 0.09 + w * 0.2], fill=(14, 20, 64))
        for _ in range(70):
            x, y, r = rnd.random() * w, rnd.random() * h * 0.5, rnd.random() * 2.5 * SS
            d.ellipse([x, y, x + r, y + r], fill=(240, 230, 200))
        base = h * 0.55
        d.rectangle([0, base, w, h], fill=(222, 200, 160))
        for k in range(3):
            x = w * (0.12 + k * 0.29)
            aw = w * 0.2
            d.rectangle([x, base + h * 0.08, x + aw, h], fill=(20, 22, 60))
            d.ellipse([x, base, x + aw, base + h * 0.16], fill=(20, 22, 60))
        glow(img, w * 0.5, h * 0.78, w * 0.12, (255, 180, 90), 160)
    else:  # jardin des machines
        gradient(img, (30, 70, 56), (12, 30, 26))
        for _ in range(26):
            x, y, r = rnd.random() * w, h * (0.4 + rnd.random() * 0.6), w * (0.06 + rnd.random() * 0.12)
            d.ellipse([x - r, y - r, x + r, y + r], fill=(40 + rnd.randrange(40), 110 + rnd.randrange(60), 70))
        for cx, cy, r in [(0.4, 0.38, 0.2), (0.66, 0.24, 0.11), (0.7, 0.52, 0.09)]:
            cx, cy, r = w * cx, h * cy, w * r
            for k in range(12):
                a = k * math.pi / 6
                d.line([(cx, cy), (cx + math.cos(a) * r * 1.2, cy + math.sin(a) * r * 1.2)], fill=(200, 170, 90), width=int(r * 0.25))
            d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(200, 170, 90))
            d.ellipse([cx - r * 0.4, cy - r * 0.4, cx + r * 0.4, cy + r * 0.4], fill=(30, 70, 56))
    return img


def wrap(text, font, width, draw):
    lines, line = [], ""
    for word in text.split():
        trial = (line + " " + word).strip()
        if draw.textlength(trial, font=font) <= width or not line:
            line = trial
        else:
            lines.append(line)
            line = word
    lines.append(line)
    return lines


def title_block(img, text, caption, dark_text):
    w, h = img.size
    shade = Image.new("RGBA", img.size, (0, 0, 0, 0))
    sd = ImageDraw.Draw(shade)
    for y in range(int(h * 0.6), h):
        a = int(200 * (y - h * 0.6) / (h * 0.4))
        sd.line([(0, y), (w, y)], fill=(0, 0, 0, 0 if dark_text else a))
    img.alpha_composite(shade)
    d = ImageDraw.Draw(img)
    font = ImageFont.truetype(SERIF_BOLD, int(w * 0.1))
    lines = wrap(text.upper(), font, w * 0.86, d)
    color = (30, 26, 40) if dark_text else (255, 250, 240)
    y = h * 0.93 - len(lines) * w * 0.12 - w * 0.05
    for line in lines:
        d.text((w / 2, y), line, font=font, fill=color, anchor="ma")
        y += w * 0.12
    small = ImageFont.truetype(SANS, int(w * 0.035))
    d.text((w / 2, y + w * 0.02), caption, font=small, fill=color, anchor="ma")


def finish(img, size):
    return img.convert("RGB").resize(size, Image.LANCZOS)


def save(img, name):
    for out in OUTPUTS:
        out.mkdir(parents=True, exist_ok=True)
        img.save(out / f"{name}.jpg", quality=86, optimize=True)


def main():
    for n in range(1, 11):
        dark = n in (7, 8)
        poster = scene(n, 500 * SS, 750 * SS, random.Random(n))
        title_block(poster, TITLES[n - 1], "", dark)
        save(finish(poster, (500, 750)), f"poster-{n}")
        save(finish(scene(n, 1280 * SS, 720 * SS, random.Random(n)), (1280, 720)), f"backdrop-{n}")
    for s in range(1, 4):
        poster = scene(3, 500 * SS, 750 * SS, random.Random(30 + s))
        title_block(poster, TITLES[2], f"SAISON {s}", False)
        save(finish(poster, (500, 750)), f"poster-s{s}")
    # Portraits : silhouettes sur fond uni, aucune vraie personne.
    tones = [(214, 150, 120), (150, 110, 90), (236, 196, 170), (120, 86, 70)]
    backs = [(120, 160, 220), (230, 170, 110), (140, 200, 170), (200, 140, 190)]
    for i in range(4):
        w, h = 300 * SS, 450 * SS
        img = Image.new("RGBA", (w, h))
        gradient(img, backs[i], lerp(backs[i], (40, 40, 60), 0.6))
        d = ImageDraw.Draw(img)
        d.ellipse([w * 0.28, h * 0.62, w * 0.72, h * 1.1], fill=lerp(backs[i], (20, 20, 30), 0.7))
        d.ellipse([w * 0.18, h * 0.72, w * 0.82, h * 1.4], fill=lerp(backs[i], (20, 20, 30), 0.7))
        d.ellipse([w * 0.3, h * 0.26, w * 0.7, h * 0.62], fill=tones[i])
        save(finish(img, (300, 450)), f"profile-{i}")


if __name__ == "__main__":
    main()
