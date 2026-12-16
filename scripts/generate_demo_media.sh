#!/usr/bin/env bash
# Generates the synthetic test media used by scripts/mock_iptv_server.py.
# Requirements: ffmpeg (with libx264 + aac, e.g. a full static build) and Python 3 + Pillow for images.
# Usage: FFMPEG_BIN=/path/to/ffmpeg MEDIA_DIR=/tmp/iptv_media ./scripts/generate_demo_media.sh
set -euo pipefail

FFMPEG_BIN="${FFMPEG_BIN:-ffmpeg}"
MEDIA_DIR="${MEDIA_DIR:-/tmp/iptv_media}"
mkdir -p "$MEDIA_DIR"/{logos,posters,posters_wide,live,movies,series}

python3 - "$MEDIA_DIR" <<'PY'
from PIL import Image, ImageDraw, ImageFont
from pathlib import Path
import random, sys
root = Path(sys.argv[1])

def font(sz, bold=True):
    candidates = [
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
    ]
    for p in candidates:
        if Path(p).exists():
            return ImageFont.truetype(p, sz)
    return ImageFont.load_default()

def grad(size, c1, c2):
    w, h = size
    im = Image.new("RGB", size)
    px = im.load()
    for y in range(h):
        for x in range(w):
            t = (x + y) / (w + h)
            px[x, y] = tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3))
    return im

logos = [
    ("ch101", "La 1", (12, 74, 110), (14, 165, 233), "L1"),
    ("ch102", "La 2", (49, 46, 129), (129, 140, 248), "L2"),
    ("ch103", "Deportes 1", (6, 78, 59), (16, 185, 129), "D1"),
    ("ch104", "Cine 24h", (76, 29, 149), (192, 38, 211), "C24"),
    ("ch105", "Noticias 24", (127, 29, 29), (249, 115, 22), "N24"),
    ("ch106", "Música TV", (131, 24, 67), (236, 72, 153), "MTV"),
]
for key, name, c1, c2, initials in logos:
    im = grad((512, 512), c1, c2)
    d = ImageDraw.Draw(im)
    d.ellipse([320, -80, 620, 220], outline=(255, 255, 255, 40), width=26)
    d.ellipse([-120, 340, 200, 660], outline=(255, 255, 255, 30), width=22)
    f = font(190); tb = d.textbbox((0, 0), initials, font=f)
    d.text(((512 - (tb[2] - tb[0])) / 2 - tb[0], (512 - (tb[3] - tb[1])) / 2 - tb[1] - 18), initials, font=f, fill=(255, 255, 255))
    f2 = font(48); tb = d.textbbox((0, 0), name, font=f2)
    d.text(((512 - (tb[2] - tb[0])) / 2 - tb[0], 392), name, font=f2, fill=(255, 255, 255))
    im.resize((256, 144), Image.LANCZOS).save(root / "logos" / f"{key}.png")
    im.resize((512, 512), Image.LANCZOS).save(root / "logos" / f"{key}_square.png")

def poster(filename, title, sub, c1, c2):
    W, H = 600, 900
    im = grad((W, H), c1, c2)
    random.seed(title)
    for _ in range(6):
        x = random.randint(-120, W); y = random.randint(40, 600); r = random.randint(140, 340)
        overlay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        ImageDraw.Draw(overlay).ellipse([x, y, x + r, y + r], outline=(255, 255, 255, random.randint(25, 70)), width=random.randint(10, 26))
        im = Image.alpha_composite(im.convert("RGBA"), overlay).convert("RGB")
    d = ImageDraw.Draw(im)
    for y in range(560, H):
        t = (y - 560) / (H - 560)
        d.line([(0, y), (W, y)], fill=tuple(int(c2[i] * (1 - t * 0.8)) for i in range(3)))
    d.multiline_text((44, 610), title, font=font(72), fill=(255, 255, 255), spacing=6)
    d.text((46, 800), sub, font=font(30, False), fill=(230, 236, 245))
    d.rounded_rectangle([46, 842, 170, 850], radius=4, fill=(255, 255, 255))
    im.save(root / "posters" / filename, quality=88)

poster("m55.jpg", "Matrix", "Ciencia ficción · 1999", (3, 20, 32), (13, 74, 88))
poster("m56.jpg", "Dune", "Aventura · 2021", (54, 32, 10), (146, 84, 18))
poster("m57.jpg", "Interstellar", "Ciencia ficción · 2014", (8, 15, 40), (37, 52, 110))
poster("m58.jpg", "Origen", "Thriller · 2010", (24, 24, 32), (74, 74, 98))
poster("m59.jpg", "Gladiator", "Acción · 2000", (46, 23, 12), (120, 63, 24))
poster("m60.jpg", "Blade Runner", "Ciencia ficción · 1982", (28, 8, 24), (110, 24, 74))
poster("s77.jpg", "The Bear", "Drama · 2022", (40, 28, 18), (150, 86, 38))
poster("s78.jpg", "Severance", "Misterio · 2022", (8, 36, 46), (18, 110, 120))
poster("s79.jpg", "La Casa de Papel", "Thriller · 2017", (64, 12, 20), (160, 36, 48))
poster("s80.jpg", "Dark", "Ciencia ficción · 2017", (10, 18, 22), (34, 58, 68))
print("demo images generated")
PY

X264="-c:v libx264 -preset veryfast -profile:v main -pix_fmt yuv420p -g 50 -keyint_min 50 -sc_threshold 0 -b:v 600k -maxrate 800k -bufsize 1200k -c:a aac -b:a 64k -ac 2"

gen_hls() {
  local id="$1" pat="$2" freq="$3"
  "$FFMPEG_BIN" -hide_banner -loglevel error -y \
    -f lavfi -i "${pat}=size=640x360:rate=25" -f lavfi -i "sine=frequency=${freq}:sample_rate=44100" -t 24 \
    $X264 -f hls -hls_time 4 -hls_playlist_type vod -hls_list_size 0 \
    -hls_segment_filename "$MEDIA_DIR/live/c${id}_%03d.ts" "$MEDIA_DIR/live/c${id}.m3u8"
}

gen_hls 101 testsrc2 440
gen_hls 103 rgbtestsrc 660
gen_hls 104 smptehdbars 550
gen_hls 105 testsrc 880
gen_hls 106 pal75bars 330

# Channel 102 is served as MPEG-TS (the .m3u8 URL intentionally returns 404 in the demo server)
"$FFMPEG_BIN" -hide_banner -loglevel error -y \
  -f lavfi -i "smptebars=size=640x360:rate=25" -f lavfi -i "sine=frequency=520:sample_rate=44100" -t 24 \
  $X264 -f mpegts "$MEDIA_DIR/live/c102.ts"

"$FFMPEG_BIN" -hide_banner -loglevel error -y \
  -f lavfi -i "testsrc2=size=640x360:rate=25" -f lavfi -i "sine=frequency=392:sample_rate=44100" -t 18 \
  $X264 -b:v 650k -movflags +faststart "$MEDIA_DIR/movies/movie_55.mp4"
"$FFMPEG_BIN" -hide_banner -loglevel error -y \
  -f lavfi -i "smptehdbars=size=640x360:rate=25" -f lavfi -i "sine=frequency=262:sample_rate=44100" -t 14 \
  $X264 -b:v 650k -movflags +faststart "$MEDIA_DIR/movies/movie_56.mp4"
"$FFMPEG_BIN" -hide_banner -loglevel error -y \
  -f lavfi -i "testsrc=size=640x360:rate=25" -f lavfi -i "sine=frequency=494:sample_rate=44100" -t 10 \
  $X264 -movflags +faststart "$MEDIA_DIR/series/episode.mp4"

echo "Demo media written to $MEDIA_DIR"
