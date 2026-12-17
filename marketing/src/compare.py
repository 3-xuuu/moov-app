# Ghép 3 phương án xếp dọc kèm nhãn A/B/C: output/compare-abc.png
from PIL import Image, ImageDraw, ImageFont
import os
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
font = ImageFont.truetype(os.path.join(root, 'fonts', 'lexend-700-latin.woff2'), 64) if False else ImageFont.truetype('/usr/share/fonts/opentype/inter/Inter-Bold.otf', 56)
labels = {'a': 'A · Sản phẩm là trung tâm', 'b': 'B · Luồng sử dụng 3 bước', 'c': 'C · Cảm xúc, bối cảnh'}
W, H, BAR, GAP = 1920, 1080, 110, 40
out = Image.new('RGB', (W + 2 * GAP, 3 * (H + BAR) + 4 * GAP), (226, 232, 240))
d = ImageDraw.Draw(out)
y = GAP
for k, text in labels.items():
    d.rectangle((GAP, y, GAP + W, y + BAR), fill=(11, 37, 81))
    d.text((GAP + 40, y + BAR // 2), text, font=font, fill='white', anchor='lm')
    im = Image.open(os.path.join(root, 'output', f'option-{k}-1920x1080.png')).convert('RGB').resize((W, H), Image.LANCZOS)
    out.paste(im, (GAP, y + BAR))
    y += BAR + H + GAP
out.save(os.path.join(root, 'output', 'compare-abc.png'))
print(out.size)
