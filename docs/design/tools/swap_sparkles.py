"""Thay các ngôi sao lấp lánh 4 cánh trong ảnh hero bằng bộ icon hành tinh (chủ dự án yêu cầu 13/11).

Chạy từ gốc repo: python3 docs/design/tools/swap_sparkles.py <bộ-hành-tinh.png>
Nguồn: docs/design/assets/hero-worlds.jpg (giữ nguyên). Ra: web/public/site/hero-worlds.webp và og.jpg.
Ngôi sao cam trên đầu robot là một phần của nhân vật nên được giữ lại.
"""
import sys
from PIL import Image, ImageFilter, ImageDraw

SRC = 'docs/design/assets/hero-worlds.jpg'
# (x, y, kích thước icon hành tinh, chỉ số icon trong bộ, góc xoay) cho từng ngôi sao nằm trên nền trống.
SPOTS = [
    (121, 124, 46, 0, -12),
    (153, 723, 40, 6, 8),
    (591, 305, 34, 4, 0),
    (594, 628, 38, 2, -10),
    (635, 60, 30, 7, 6),
    (899, 38, 40, 3, 0),
    (962, 354, 36, 1, 10),
    (1462, 364, 34, 8, -6),
    (1210, 820, 38, 5, 0),
    (822, 820, 30, 9, 0),
]
CLEAR_R = 24

def planets(path):
    sheet = Image.open(path).convert('RGBA')
    alpha = sheet.getchannel('A').point(lambda v: 255 if v > 20 else 0)
    w, h = sheet.size
    px = alpha.load()
    seen = set()
    boxes = []
    for y in range(0, h, 2):
        for x in range(0, w, 2):
            if px[x, y] and (x, y) not in seen:
                stack = [(x, y)]; seen.add((x, y))
                x0 = x1 = x; y0 = y1 = y
                while stack:
                    cx, cy = stack.pop()
                    x0, x1, y0, y1 = min(x0, cx), max(x1, cx), min(y0, cy), max(y1, cy)
                    for nx, ny in ((cx + 2, cy), (cx - 2, cy), (cx, cy + 2), (cx, cy - 2)):
                        if 0 <= nx < w and 0 <= ny < h and px[nx, ny] and (nx, ny) not in seen:
                            seen.add((nx, ny)); stack.append((nx, ny))
                if (x1 - x0) > 60:
                    boxes.append((x0, y0, x1 + 1, y1 + 1))
    # đọc theo hàng: hai hàng, mỗi hàng 5 icon, trái sang phải
    boxes.sort(key=lambda b: (b[1] // 300, b[0]))
    return [sheet.crop(b) for b in boxes]

def main():
    icons = planets(sys.argv[1])
    assert len(icons) == 10, f'cần 10 icon, đọc được {len(icons)}'
    im = Image.open(SRC).convert('RGB')
    for x, y, size, idx, angle in SPOTS:
        # Xoá ngôi sao: tô đĩa bằng màu trung bình của vòng quanh nó, viền mờ để không lộ mép.
        ring = im.crop((x - CLEAR_R - 8, y - CLEAR_R - 8, x + CLEAR_R + 8, y + CLEAR_R + 8))
        fill = Image.new('RGB', ring.size, ring.resize((1, 1), Image.BOX).getpixel((0, 0)))
        mask = Image.new('L', ring.size, 0)
        ImageDraw.Draw(mask).ellipse((8, 8, ring.size[0] - 8, ring.size[1] - 8), fill=255)
        mask = mask.filter(ImageFilter.GaussianBlur(6))
        im.paste(Image.composite(fill, ring, mask), (x - CLEAR_R - 8, y - CLEAR_R - 8))
        icon = icons[idx]
        scale = size / max(icon.size)
        icon = icon.resize((max(1, round(icon.width * scale)), max(1, round(icon.height * scale))), Image.LANCZOS)
        icon = icon.rotate(angle, resample=Image.BICUBIC, expand=True)
        im.paste(icon, (x - icon.width // 2, y - icon.height // 2), icon)
    im.save('web/public/site/hero-worlds.webp', quality=74, method=6)
    # og.jpg: cắt 1200x630 từ giữa-phải của ảnh, như trước (xem plan, mục SEO).
    og = im.crop((0, 0, 1536, 806)).resize((1200, 630), Image.LANCZOS)
    og.save('web/public/site/og.jpg', quality=88)

main()
