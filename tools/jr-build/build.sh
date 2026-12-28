#!/usr/bin/env bash
# Dựng "Sân khấu Bé" (ScratchJr gốc, BSD-3-Clause) từ nguồn đã ghim commit + patch + bộ hình riêng của Moov (Nhóm 10, J0 + phần dựng của J2).
#   bash tools/jr-build/build.sh
# Kết quả (trong tools/jr-build/dist/, không vào git):
#   jr/                       thư mục sẵn sàng chép vào web/public/jr/ (editor.html là trang vào; xem README.md)
#   jr-<phiên bản>.tar.gz     cùng nội dung, thứ tự và thời gian trong gói cố định (WAV có thể lệch bit giữa các phiên bản Node: xem art/LICENSE-ART.md)
# Biến môi trường (chỉ để thử, mặc định đúng như bản thật): JR_REPO = nơi clone (đường dẫn hay URL) thay cho GitHub.
#   moov-jr.json ghi upstream.url = địa chỉ GitHub của ScratchJr; chỉ khi đặt JR_REPO thì url là giá trị đó và có thêm "override": true.
# Phiên bản băm cả build.sh, patches/, files/, art/ (nguồn hình, manifest, bộ sinh, giấy phép hình) và NOTICE.txt, nên sửa bất kỳ thứ gì trong số đó là đổi phiên bản.
# README.md và test/ không tính (không đi vào bản phân phối).
set -euo pipefail

SHA=ff15b0f5f0eb404c87a7554e43e18992f50bd32d
UPSTREAM=https://github.com/scratchfoundation/scratchjr.git
REPO="${JR_REPO:-$UPSTREAM}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="$HERE/work"
DIST="$HERE/dist"
SITE="$DIST/jr"

PATCHHASH="$(cd "$HERE" && cat build.sh NOTICE.txt patches/*.patch $(find files art -type f | LC_ALL=C sort) | sha256sum | cut -c1-8)"
VERSION="${SHA:0:7}-$PATCHHASH"

# 1. Nguồn đã ghim
mkdir -p "$DIST"
if [ ! -d "$WORK/.git" ]; then
  git init -q "$WORK"
  git -C "$WORK" remote add origin "$REPO"
fi
# Mỗi lần dựng đặt lại nơi clone: work/ cũ có thể còn trỏ vào JR_REPO của lần thử trước (lẫn nguồn thử vào bản thật)
git -C "$WORK" remote set-url origin "$REPO"
git -C "$WORK" fetch -q --depth 1 origin "$SHA"
git -C "$WORK" checkout -q --force "$SHA"
git -C "$WORK" clean -fdq -e node_modules

# 2. Patch của Moov, file thêm (cài đặt, logo, shim, bộ nạp), rồi bộ hình riêng
for p in "$HERE"/patches/*.patch; do
  git -C "$WORK" apply --whitespace=nowarn "$p"
done
cp -r "$HERE"/files/. "$WORK"/
SRC="$WORK/editions/free/src"
# Bản gốc chỉ kèm 1 nhân vật (Star), 1 nền (Farm) và ít âm thanh: bỏ hết, thay bằng bộ hình của Moov
rm -rf "$SRC/svglibrary" "$SRC/samples" "$SRC/pop.mp3"
node "$HERE/art/build-art.mjs" "$SRC"

# 3. Dựng bundle
cd "$WORK"
# npm ci xoá và cài lại node_modules (vài phút vì lockfile cũ): bỏ qua khi package-lock.json không đổi từ lần cài trước
LOCKSUM="$(sha256sum package-lock.json | cut -d' ' -f1)"
if [ "$(cat node_modules/.moov-ci-stamp 2>/dev/null || true)" != "$LOCKSUM" ]; then
  npm ci --ignore-scripts --no-audit --no-fund
  printf '%s' "$LOCKSUM" > node_modules/.moov-ci-stamp
fi
rm -rf src/build/bundles
NODE_OPTIONS=--openssl-legacy-provider npx webpack --mode=production --hide-modules

# 4. Lắp thư mục ra: chỉ trang soạn. Bỏ lobby, trang nhà, trợ giúp, video giới thiệu, map nguồn, các ngôn ngữ khác.
rm -rf "$SITE"
mkdir -p "$SITE"
cp -rL "$SRC/." "$SITE/"                  # -L: app.bundle.js trong repo là symlink
cp "$WORK/src/build/bundles/app.bundle.js" "$SITE/app.bundle.js"
cd "$SITE"
rm -f app.bundle.js.map index.html home.html gettingstarted.html
rm -rf inapp assets/start
# Logo và màn nạp của bản gốc không còn ai dùng (patch 0003/0005 đã trỏ sang logo/màn nạp của Moov); verify-dist.mjs fail nếu còn
rm -f assets/pinfologo.png assets/loading.png assets/ui/fliplogo2.svg
rm -f css/lobby.css css/start.css css/thumbs.css css/gs.css   # CSS của màn lobby/giới thiệu; trang soạn không nạp
find assets/lobby -type f ! -name 'pmask*' ! -name 'projectmask*' -delete
find localizations -type f ! -name 'vi.json' ! -name 'en.json' ! -name 'zh.json' ! -name 'fr.json' ! -name 'es.json' ! -name 'id.json' -delete
find . \( -name 'Thumbs.db' -o -name '.DS_Store' \) -delete
# Giấy phép đi kèm bản phân phối (BSD-3 buộc giữ nguyên thông báo bản quyền; font Roboto đã có assets/fonts/LICENSE.txt)
cp "$WORK/LICENSE" "$SITE/LICENSE-ScratchJr.txt"
cp "$HERE/NOTICE.txt" "$SITE/NOTICE.txt"
cp "$HERE/art/LICENSE-ART.md" "$SITE/LICENSE-ART.md"
if [ -n "${JR_REPO:-}" ]; then OVERRIDE=true; UPSTREAM_URL="${REPO%.git}"; else OVERRIDE=false; UPSTREAM_URL="${UPSTREAM%.git}"; fi
printf '{"name":"moov-jr","version":"%s","upstream":{"url":"%s","commit":"%s","override":%s}}\n' "$VERSION" "$UPSTREAM_URL" "$SHA" "$OVERRIDE" > "$SITE/moov-jr.json"

# 5. Kiểm: thiếu tệp tham chiếu nào là dừng, rồi gói
node "$HERE/art/verify-dist.mjs" "$SITE"
OUT="$DIST/jr-$VERSION.tar.gz"
TMP="$DIST/.jr-$VERSION.tar.gz.tmp"
trap 'rm -f "$TMP"' EXIT
tar --sort=name --owner=0 --group=0 --numeric-owner --mtime='2026-01-01 00:00Z' -C "$SITE" -czf "$TMP" .
# Ngân sách 5 MiB gzip: kiểm trên tệp tạm; vượt thì dừng, KHÔNG để gói vượt ngân sách trong dist/ và không xoá gói tốt cũ
LIMIT=$((5 * 1024 * 1024))
SIZE=$(stat -c %s "$TMP")
if [ "$SIZE" -gt "$LIMIT" ]; then echo "VƯỢT ngân sách 5 MiB gzip ($SIZE B)" >&2; exit 1; fi
find "$DIST" -maxdepth 1 -name 'jr-*.tar.gz' -delete   # chỉ giữ gói của phiên bản vừa dựng
mv -f "$TMP" "$OUT"

RAW=$(du -sb "$SITE" | cut -f1)
BUNDLE_GZ=$(gzip -9 -c "$SITE/app.bundle.js" | wc -c)
echo "version:   $VERSION"
echo "dir:       $SITE"
echo "archive:   $OUT"
echo "sha256:    $(sha256sum "$OUT" | cut -d' ' -f1)"
echo "size:      raw $RAW B, tar.gz $SIZE B (app.bundle.js gzip $BUNDLE_GZ B; ngân sách $LIMIT B)"
