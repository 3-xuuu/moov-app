#!/usr/bin/env python3
"""Dựng ảnh tile đường mòn của Moov từ ảnh gốc AI (Nhóm 13, T5).

Cùng phép với `SeamBlender` của api: trộn 96 hàng cuối vào 96 hàng đầu (smoothstep) rồi cắt đuôi, để hàng cuối nối thẳng vào hàng đầu. Sau đó phóng gấp đôi (Lanczos + unsharp) thành
`public/site/trail/<slug>/tile.webp` (2048 px) và `tile-sm.webp` (512 px), và in cảnh mẫu (mẫu `trail-<slug>.json`): chấm bài đặt theo tâm con đường ở bốn mức cao 12,5%, 37,5%,
62,5%, 87,5%.

Hướng ngang: đặt slug có hậu tố `-h` (ví dụ `pyramid-h`): ảnh được hoán đổi hàng cột để dùng cùng phép nối dọc, ra `tile-h.webp`, `tile-h-sm.webp`, cảnh có `dir: "h"`.

Dùng: python3 scripts/build-trail-tile.py <slug> <ảnh-gốc.png> [màu-đường: r,g,b]
Cần Pillow. Màu đường mặc định lấy ở giữa ảnh.
"""
import json
import sys
from pathlib import Path

from PIL import Image, ImageFilter

BAND = 96


def blend(im: Image.Image) -> Image.Image:
    w, h = im.size
    tail = im.crop((0, h - BAND, w, h))
    head = im.crop((0, 0, w, BAND))
    mask = Image.new("L", (1, BAND))
    for y in range(BAND):
        t = y / (BAND - 1)
        mask.putpixel((0, y), round(255 * t * t * (3 - 2 * t)))
    mixed = Image.composite(head, tail, mask.resize((w, BAND)))
    out = im.crop((0, 0, w, h - BAND))
    out.paste(mixed, (0, 0))
    return out


def road_center(im: Image.Image, y: int, ref: tuple[int, int, int]) -> int:
    w = im.width
    px = im.load()
    xs = [x for x in range(int(w * 0.2), int(w * 0.8)) if sum(abs(px[x, y][i] - ref[i]) for i in range(3)) < 70]
    if not xs:
        return 500
    xs.sort()
    return round(xs[len(xs) // 2] / w * 1000)


def main() -> None:
    slug, src = sys.argv[1], Path(sys.argv[2])
    horizontal = slug.endswith("-h")
    world = slug[:-2] if horizontal else slug
    suffix = "-h" if horizontal else ""
    im = Image.open(src).convert("RGB")
    if horizontal:
        im = im.transpose(Image.TRANSPOSE)
    out = blend(im)  # luôn làm việc ở dạng dọc
    w, h = out.size
    ref = tuple(int(v) for v in sys.argv[3].split(",")) if len(sys.argv) > 3 else out.getpixel((w // 2, h // 2))
    pins = [[road_center(out, round(h * f), ref), round(f * 1000)] for f in (0.125, 0.375, 0.625, 0.875)]
    strip = [out.getpixel((x, y)) for x in (4, 12, w - 12, w - 4) for y in range(0, h, 40)]
    sky = "#%02x%02x%02x" % tuple(sorted(c[i] for c in strip)[len(strip) // 2] for i in range(3))
    if horizontal:
        out = out.transpose(Image.TRANSPOSE)
        pins = [[y, x] for x, y in pins]
        w, h = out.size
    dest = Path(__file__).resolve().parent.parent / "public" / "site" / "trail" / world
    dest.mkdir(parents=True, exist_ok=True)
    big = out.resize((w * 2, h * 2), Image.LANCZOS).filter(ImageFilter.UnsharpMask(radius=1.5, percent=60, threshold=2))
    big.save(dest / f"tile{suffix}.webp", quality=72, method=6)
    long_side = max(w, h)
    small = out.resize((round(w * 512 / long_side), round(h * 512 / long_side)), Image.LANCZOS) if horizontal else out.resize((512, round(h * 512 / w)), Image.LANCZOS)
    small.save(dest / f"tile{suffix}-sm.webp", quality=80, method=6)
    tile = {"art": {"moov": f"{world}/tile{suffix}"}, "ratio": [w, h], "sky": sky, "pins": pins}
    if horizontal:
        tile = {"dir": "h", **tile}
    print(json.dumps({"kind": "trail", "tile": tile}, indent=1))


if __name__ == "__main__":
    main()
