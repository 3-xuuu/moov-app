import re, sys, base64, urllib.request, os
out = sys.argv[1]
UA = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36'
fams = {'lexend': 'family=Lexend:wght@400;500;600;700;800', 'inter': 'family=Inter:wght@400;500;600;700;800'}
for key, q in fams.items():
    css = urllib.request.urlopen(urllib.request.Request(f'https://fonts.googleapis.com/css2?{q}&display=swap', headers={'User-Agent': UA}), timeout=20).read().decode()
    keep, cache = [], {}
    for subset, block in re.findall(r'/\* (\S+) \*/\s*(@font-face \{.*?\})', css, re.S):
        if subset not in ('vietnamese', 'latin', 'latin-ext'):
            continue
        url = re.search(r'url\((https://[^)]+)\)', block).group(1)
        if url not in cache:
            data = urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': UA}), timeout=20).read()
            cache[url] = 'data:font/woff2;base64,' + base64.b64encode(data).decode()
        keep.append(block.replace(url, cache[url]))
    open(os.path.join(out, key + '.css'), 'w').write('\n'.join(keep))
    print(key, len(keep), 'blocks', sum(len(v) for v in cache.values()) // 1024, 'KB')
