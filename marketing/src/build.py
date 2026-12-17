# Ghép font (fonts/fonts.css) vào từng phương án: src/option-*.html -> option-*.html
import glob, os
here = os.path.dirname(os.path.abspath(__file__)); root = os.path.dirname(here)
fonts = open(os.path.join(root, 'fonts/fonts.css')).read()
for src in sorted(glob.glob(os.path.join(here, '*.html'))):
    out = os.path.join(root, os.path.basename(src))
    open(out, 'w').write(open(src).read().replace('/*FONTS*/', fonts))
    print('built', os.path.basename(out))
