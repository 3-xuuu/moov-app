import sys, glob
from PIL import Image
d, out, per, cols, tw = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4]), int(sys.argv[5])
fs = sorted(glob.glob(d + '/*.png'))
for k in range(0, len(fs), per):
    ims = [Image.open(f) for f in fs[k:k + per]]
    for im in ims: im.thumbnail((tw, 2000))
    rows = [ims[i:i + cols] for i in range(0, len(ims), cols)]
    H = sum(max(im.size[1] for im in r) for r in rows)
    sh = Image.new('RGB', (tw * cols, H), 'white'); y = 0
    for r in rows:
        for j, im in enumerate(r): sh.paste(im, (j * tw, y))
        y += max(im.size[1] for im in r)
    sh.save(f'{out}{k // per}.jpg', quality=80)
print(len(fs))
