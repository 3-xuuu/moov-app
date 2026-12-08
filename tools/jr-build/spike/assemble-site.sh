#!/usr/bin/env bash
# Dựng thư mục thử từ bản clone ScratchJr đã `npm ci` và webpack (xem ../README.md).
# Dùng: assemble-site.sh <thư mục scratchjr> <thư mục ra>
set -euo pipefail
SRC=$(cd "$1" && pwd)
OUT=$2
HERE=$(cd "$(dirname "$0")" && pwd)
# Chỉ xoá thư mục ra khi nó rỗng, chưa có, hoặc chính script này dựng ra (có file dấu): tránh `rm -rf` nhầm.
MARK=.moov-jr-site
if [ -e "$OUT" ]; then
  OUT=$(cd "$OUT" && pwd)
  if [ "$OUT" = / ] || [ "$OUT" = "$HOME" ] || [ "$OUT" = "$SRC" ]; then echo "từ chối ghi vào $OUT" >&2; exit 1; fi
  if [ -n "$(ls -A "$OUT")" ] && [ ! -e "$OUT/$MARK" ]; then echo "$OUT không rỗng và không do script này dựng" >&2; exit 1; fi
  find "$OUT" -mindepth 1 -delete
fi
mkdir -p "$OUT" && touch "$OUT/$MARK"
cp -rL "$SRC/editions/free/src/." "$OUT/"   # -L: app.bundle.js trong repo là symlink
cp "$SRC/src/build/bundles/app.bundle.js" "$OUT/app.bundle.js"
rm -f "$OUT/app.bundle.js.map" "$OUT/assets/lobby/intro.mp4"
cp "$HERE/moov-jr-shim.js" "$HERE/moov-jr-loader.js" "$HERE/parent.html" "$OUT/"
for page in index editor home; do
  # sed -i khác nhau giữa GNU và BSD: ghi qua file tạm cho chạy được cả hai
  sed 's#<script type="text/javascript" src="app.bundle.js"></script>#<script src="moov-jr-shim.js"></script><script src="moov-jr-loader.js"></script>#' "$OUT/$page.html" > "$OUT/$page.html.tmp" && mv "$OUT/$page.html.tmp" "$OUT/$page.html"
  grep -q moov-jr-loader "$OUT/$page.html" || { echo "không chèn được script vào $page.html" >&2; exit 1; }
done
echo "xong: $OUT"
