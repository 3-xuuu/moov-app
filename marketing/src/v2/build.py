# Ghép font vào bản v2: src/v2/*.html -> v2/*.html (font dùng chung ở marketing/fonts).
import glob, os
here = os.path.dirname(os.path.abspath(__file__)); root = os.path.dirname(os.path.dirname(here))
fonts = open(os.path.join(root, 'fonts/fonts.css')).read().replace('url(fonts/', 'url(../fonts/')
for src in sorted(glob.glob(os.path.join(here, '*.html'))):
    out = os.path.join(root, 'v2', os.path.basename(src))
    open(out, 'w').write(open(src).read().replace('/*FONTS*/', fonts))
    print('built', os.path.basename(out))
