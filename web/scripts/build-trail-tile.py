#!/usr/bin/env python3
"""Dựng ảnh tile đường mòn của Moov từ ảnh gốc AI (Nhóm 13, T5).

Cùng phép với `SeamBlender` của api: trộn 96 hàng cuối vào 96 hàng đầu (smoothstep) rồi cắt đuôi, để hàng cuối nối thẳng vào hàng đầu. Sau đó phóng gấp đôi (Lanczos + unsharp) thành
`public/site/trail/<slug>/tile.webp` (2048 px) và `tile-sm.webp` (512 px), và in cảnh mẫu (mẫu `trail-<slug>.json`): chấm bài đặt theo tâm con đường ở bốn mức cao 12,5%, 37,5%,
62,5%, 87,5%.

Hướng ngang: đặt slug có hậu tố `-h` (ví dụ `pyramid-h`): ảnh được hoán đổi hàng cột để dùng cùng phép nối dọc, ra `tile-h.webp`, `tile-h-sm.webp`, cảnh có `dir: "h"`.

Khuôn đường uốn rộng (Nhóm 14): slug có hậu tố `/road` (ví dụ `robot/road`) ra `road.webp`, `road-sm.webp`; chấm lấy từ khuôn (`trail-road-guide.mjs`), không dò. Ảnh đã cao đúng một
chu kỳ (tỉ lệ 1024x1440, như `build-sky-trail.mjs` vẽ ra) thì mép đã khớp sẵn nên không trộn. KHÔNG ghi đè `tile.webp` cũ: thế giới riêng của trung tâm còn trỏ tới nó với chấm cũ.

Dùng: python3 scripts/build-trail-tile.py <slug> <ảnh-gốc.png> [màu-đường: r,g,b]
Cần Pillow. Màu đường mặc định lấy ở giữa ảnh.
"""
import json
import sys
from pathlib import Path

from PIL import Image, ImageFilter

BAND = 96
# Khuôn đường uốn rộng: tỉ lệ một chu kỳ và 6 chấm, in ra từ `trail-road-guide.mjs`.
ROAD_RATIO = (1024, 1440)
ROAD_PINS = [[725, 111], [500, 250], [275, 389], [275, 611], [500, 750], [725, 889]]


def blend(im: Image.Image, band: int = BAND) -> Image.Image:
    w, h = im.size
    tail = im.crop((0, h - band, w, h))
    head = im.crop((0, 0, w, band))
    mask = Image.new("L", (1, band))
    for y in range(band):
        t = y / (band - 1)
        mask.putpixel((0, y), round(255 * t * t * (3 - 2 * t)))
    mixed = Image.composite(head, tail, mask.resize((w, band)))
    out = im.crop((0, 0, w, h - band))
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


def edge_sky(im: Image.Image) -> str:
    w, h = im.size
    strip = [im.getpixel((x, y)) for x in (4, 12, w - 12, w - 4) for y in range(0, h, 40)]
    return "#%02x%02x%02x" % tuple(sorted(c[i] for c in strip)[len(strip) // 2] for i in range(3))


def road(world: str, src: Path) -> None:
    im = Image.open(src).convert("RGB")
    if im.width * ROAD_RATIO[1] != im.height * ROAD_RATIO[0]:
        # Dải trộn theo cỡ ảnh: khuôn 1024x1536 thừa đúng 96 hàng, ảnh gấp đôi thì thừa 192.
        im = blend(im, round(BAND * im.width / ROAD_RATIO[0]))
    dest = Path(__file__).resolve().parent.parent / "public" / "site" / "trail" / world
    dest.mkdir(parents=True, exist_ok=True)
    rw, rh = ROAD_RATIO
    big = im if im.size == (rw * 2, rh * 2) else im.resize((rw * 2, rh * 2), Image.LANCZOS).filter(ImageFilter.UnsharpMask(radius=1.5, percent=60, threshold=2))
    big.save(dest / "road.webp", quality=72, method=6)
    im.resize((512, 720), Image.LANCZOS).save(dest / "road-sm.webp", quality=80, method=6)
    print(json.dumps({"kind": "trail", "tile": {"art": {"moov": f"{world}/road"}, "ratio": [rw, rh], "sky": edge_sky(im), "pins": ROAD_PINS}}, indent=1))


def main() -> None:
    slug, src = sys.argv[1], Path(sys.argv[2])
    if slug.endswith("/road"):
        road(slug[: -len("/road")], src)
        return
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
    sky = edge_sky(out)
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
