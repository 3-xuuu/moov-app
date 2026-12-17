# Build trang tự chứa: thay /*FONTS*/ bằng fonts.css (font nhúng base64) và nhúng mọi ảnh src="..." / url(...) thành data URI.
# Chạy: python3 src/final/build.py <src.html> <out.html>
import base64, mimetypes, os, re, sys
here = os.path.dirname(os.path.abspath(__file__)); root = os.path.dirname(os.path.dirname(here))
src, out = sys.argv[1], sys.argv[2]
html = open(src).read()
fonts = open(os.path.join(root, 'fonts/fonts.css')).read()
def inline_font(m):
    p = os.path.join(root, 'fonts', m.group(1))
    return 'url(data:font/woff2;base64,' + base64.b64encode(open(p, 'rb').read()).decode() + ')'
fonts = re.sub(r"url\(['\"]?(?:fonts/)?([\w.-]+\.woff2)['\"]?\)", inline_font, fonts)
html = html.replace('/*FONTS*/', fonts)
base = os.path.dirname(os.path.abspath(src))
html = re.sub(r'<link rel="stylesheet" href="([^"]+)">', lambda m: '<style>' + open(os.path.join(base, m.group(1))).read() + '</style>', html)
def data(path):
    p = os.path.normpath(os.path.join(base, path))
    mt = mimetypes.guess_type(p)[0] or ('image/webp' if p.endswith('.webp') else 'application/octet-stream')
    return f'data:{mt};base64,' + base64.b64encode(open(p, 'rb').read()).decode()
html = re.sub(r'src="(?!data:|https?:)([^"]+)"', lambda m: f'src="{data(m.group(1))}"', html)
html = re.sub(r"url\('(?!data:)([^']+\.(?:png|jpg|jpeg|webp))'\)", lambda m: f"url('{data(m.group(1))}')", html)
os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
open(out, 'w').write(html)
print('built', out, len(html) // 1024, 'KB')
