#!/usr/bin/env python3
"""Dựng nền màn làm bài và phòng thi (Nhóm 14, U4) từ tranh thế giới đang có `public/site/world-map-<slug>.webp`: không gọi AI, không tốn phí.

Tranh gốc nhiều chi tiết nên làm mờ rồi phủ sáng bằng màu nhạt của thế giới: em nhận ra cảnh mà không bị kéo mắt khỏi câu hỏi. Bản `-sm` cho điện thoại.

Dùng: python3 scripts/build-scene.py <thư-mục-ra> [webp|jpg]
"""
import sys
from pathlib import Path

from PIL import Image, ImageFilter

TINT = {"robot": "#cfe6ff", "jungle": "#dff5cf", "ocean": "#c9f3fb", "space": "#cfc8ff", "pyramid": "#ffecc4", "ice": "#e6f5ff", "castle": "#ffe3f4", "sky": "#dcefff"}
VEIL, BLUR = 0.46, 9
SITE = Path(__file__).resolve().parent.parent / "public" / "site"


def main() -> None:
    out, ext = Path(sys.argv[1]), sys.argv[2] if len(sys.argv) > 2 else "webp"
    out.mkdir(parents=True, exist_ok=True)
    for slug, tint in TINT.items():
        art = Image.open(SITE / f"world-map-{slug}.webp").convert("RGB").resize((1920, 1080), Image.LANCZOS).filter(ImageFilter.GaussianBlur(BLUR))
        art = Image.blend(art, Image.new("RGB", art.size, tint), VEIL)
        name = f"scene-{slug}.jpg" if ext == "jpg" else f"{slug}.webp"
        art.save(out / name, quality=84 if ext == "jpg" else 72)
        if ext == "webp":
            art.resize((960, 540), Image.LANCZOS).save(out / f"{slug}-sm.webp", quality=74)


if __name__ == "__main__":
    main()
