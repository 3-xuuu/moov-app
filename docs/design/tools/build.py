"""Dựng mockup HTML tự chứa để chụp và đẩy lên Figma (html_to_figma không tải tài nguyên ngoài).

Usage: python3 -I docs/design/tools/build.py <nguồn.html> <ra.html>

Thay trong file nguồn:
  <!--FONTS:lexend,inter-->   font Google nhúng base64 (cache ở docs/design/.cache, tự tải lần đầu)
  <!--CSS:v3/kit.css-->       chèn file CSS trong docs/design
  {{LOGO}} {{MARK}}           logo Moov App (assets/moov-logo.png, moov-mark.png)
  {{img:tên.png@360}}         ảnh trong assets, thu nhỏ cạnh dài về 360px
  {{i:tên:cỡ:nét}}            icon Lucide (tools/icons.py)
"""
import base64
import io
import os
import re
import subprocess
import sys

TOOLS = os.path.dirname(os.path.abspath(__file__))
DESIGN = os.path.dirname(TOOLS)
ASSETS = os.path.join(DESIGN, 'assets')
CACHE = os.path.join(DESIGN, '.cache')
sys.path.insert(0, TOOLS)

src, out = sys.argv[1], sys.argv[2]
html = open(src, encoding='utf-8').read()


def fonts(m):
    keys = [k.strip() for k in m.group(1).split(',')]
    if any(not os.path.exists(os.path.join(CACHE, k + '.css')) for k in keys):
        os.makedirs(CACHE, exist_ok=True)
        subprocess.run([sys.executable, '-I', os.path.join(TOOLS, 'fonts.py'), CACHE], check=True)
    return '<style>' + '\n'.join(open(os.path.join(CACHE, k + '.css')).read() for k in keys) + '</style>'


def b64(path):
    return base64.b64encode(open(path, 'rb').read()).decode()


html = re.sub(r'<!--FONTS:([a-z,]+)-->', fonts, html)
html = re.sub(r'<!--CSS:([\w./-]+)-->',
              lambda m: '<style>' + open(os.path.join(DESIGN, m.group(1)), encoding='utf-8').read() + '</style>', html)
html = html.replace('{{LOGO}}', 'data:image/png;base64,' + b64(os.path.join(ASSETS, 'moov-logo.png')))
html = html.replace('{{MARK}}', 'data:image/png;base64,' + b64(os.path.join(ASSETS, 'moov-mark.png')))

_cache = {}


def img(m):
    fn, size = m.group(1), m.group(2)
    key = fn + (size or '')
    if key not in _cache:
        ext = fn.rsplit('.', 1)[1]
        mime = {'webp': 'image/webp', 'jpg': 'image/jpeg', 'png': 'image/png'}[ext]
        data = open(os.path.join(ASSETS, fn), 'rb').read()
        if size:
            from PIL import Image
            im = Image.open(io.BytesIO(data))
            im.thumbnail((int(size), int(size)), Image.LANCZOS)
            buf = io.BytesIO()
            if ext == 'jpg':
                im.convert('RGB').save(buf, 'JPEG', quality=80, optimize=True)
            else:
                im.save(buf, 'PNG', optimize=True)
            data = buf.getvalue()
        _cache[key] = f'data:{mime};base64,' + base64.b64encode(data).decode()
    return _cache[key]


html = re.sub(r'\{\{img:([\w.-]+?)(?:@(\d+))?\}\}', img, html)

# Icon Lucide: lấy bảng P trong icons.py (không chạy phần CLI của file đó).
_icons = {}
exec(open(os.path.join(TOOLS, 'icons.py'), encoding='utf-8').read().split('src, out = sys.argv')[0], _icons)
P = _icons['P']


def icon(m):
    name, size, sw = m.group(1), m.group(2) or '20', m.group(3) or '2'
    if name not in P:
        raise SystemExit('thiếu icon ' + name)
    return (f'<svg class="ic" width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" '
            f'stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round">{P[name]}</svg>')


html = re.sub(r'\{\{i:([a-z-]+)(?::(\d+))?(?::([\d.]+))?\}\}', icon, html)

left = sorted(set(re.findall(r'\{\{[^}]{0,40}\}\}', html)))
if left:
    print('CẢNH BÁO còn placeholder:', left[:10])
os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
open(out, 'w', encoding='utf-8').write(html)
print(out, len(html) // 1024, 'KB')
