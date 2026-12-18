"""Cắt ảnh đầu và vai (vuông 256 px, nhân vật ở giữa) từ ảnh toàn thân của mỗi trang phục: web/public/site/shop/outfit-*.webp -> outfit-*-bust.webp.

Avatar tròn dùng ảnh này (`outfitBust` trong web/src/features/student/ui/hub/shop.ts): ảnh toàn thân đặt vào vòng tròn thì nhân vật nhỏ, lệch và mất đầu hay chân.
Chạy lại khi thêm trang phục mới: python3 docs/design/tools/bust.py (cần Pillow).
"""
import glob
import os

from PIL import Image

SHOP = os.path.join(os.path.dirname(__file__), '..', '..', '..', 'web', 'public', 'site', 'shop')
OUT = 256

for path in sorted(glob.glob(os.path.join(SHOP, 'outfit-*.webp'))):
    if path.endswith('-bust.webp'):
        continue
    im = Image.open(path).convert('RGBA')
    left, top, right, _ = im.getchannel('A').getbbox()
    side = right - left  # vuông theo bề ngang nhân vật: đầu, vai và ngực trên
    x0 = (left + right) // 2 - side // 2
    y0 = max(0, top - int(side * 0.02))
    crop = Image.new('RGBA', (side, side), (0, 0, 0, 0))
    crop.paste(im.crop((max(0, x0), y0, min(im.width, x0 + side), min(im.height, y0 + side))), (max(0, -x0), 0))
    crop.resize((OUT, OUT), Image.LANCZOS).save(path[:-5] + '-bust.webp', 'WEBP', quality=88)
