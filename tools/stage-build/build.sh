#!/usr/bin/env bash
# Dựng trình soạn Sân khấu Khối (TurboWarp, GPL-3.0) từ nguồn đã ghim commit + patch của Moov (Nhóm 9, S2).
#   bash tools/stage-build/build.sh [--write-lock]
# Kết quả (trong tools/stage-build/dist/, không vào git):
#   stage-<phiên bản>.tar.gz         bản build, giải nén ra public/stage/<phiên bản>/ (copy-stage.mjs làm việc này)
#   stage-<phiên bản>-source.tar.gz  nguồn tương ứng (commit ghim + patch + file thêm + build.sh), để đáp ứng GPL
# In sha256 của hai gói. --write-lock ghi phiên bản, sha256, upstream (repo + commit ghim) và source.sha256 vào web/stage.lock.json; khi phiên bản đổi thì xoá `url` và
# `source.url` (đang trỏ tới bản cũ): người triển khai tải hai gói lên bucket công khai rồi điền lại, copy-stage.mjs (STAGE_REQUIRED=1) kiểm cả hai.
# Phiên bản băm cả build.sh (có trong gói nguồn), nên sửa build.sh là đổi phiên bản; README.md không nằm trong gói nguồn.
set -euo pipefail

SHA=b644dd6c1cf2806290dfede6d550cfd5bd0e0de5
REPO=https://github.com/TurboWarp/scratch-gui.git
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="$HERE/work"
DIST="$HERE/dist"
LOCK="$HERE/../../web/stage.lock.json"

# Phiên bản = commit ghim + băm của patch và file thêm: đổi patch thì phiên bản đổi, trình duyệt không giữ bản cũ.
PATCHHASH="$(cd "$HERE" && cat build.sh patches/*.patch patches-vm/*.patch $(find files -type f | LC_ALL=C sort) | sha256sum | cut -c1-8)"
VERSION="${SHA:0:7}-$PATCHHASH"

mkdir -p "$DIST"
if [ ! -d "$WORK/.git" ]; then
  git init -q "$WORK"
  git -C "$WORK" remote add origin "$REPO"
fi
git -C "$WORK" fetch -q --depth 1 origin "$SHA"
git -C "$WORK" checkout -q --force "$SHA"
git -C "$WORK" clean -fdq -e node_modules

for p in "$HERE"/patches/*.patch; do
  git -C "$WORK" apply --whitespace=nowarn "$p"
done
cp -r "$HERE"/files/. "$WORK"/

cd "$WORK"
npm ci --ignore-scripts --no-audit --no-fund
# Patch vào node_modules (scratch-vm) phải áp SAU npm ci: npm ci xoá và dựng lại thư mục này.
for p in "$HERE"/patches-vm/*.patch; do
  git -C "$WORK" apply --whitespace=nowarn "$p"
done
rm -rf build
NODE_ENV=production npx webpack --bail

# Bỏ những gì Moov không dùng hoặc không được phát (map nguồn, trang thử nhúng, trang riêng tư của TurboWarp, manifest PWA riêng của nó).
rm -f build/*.map build/embedtest.html build/embedtestbad.html build/privacy.html build/robots.txt build/manifest.webmanifest build/favicon.ico
find build -name '*.map' -delete

OUT="$DIST/stage-$VERSION.tar.gz"
tar --sort=name --owner=0 --group=0 --numeric-owner --mtime='2026-01-01 00:00Z' -C build -czf "$OUT" .

SRC="$DIST/stage-$VERSION-source.tar.gz"
tar --sort=name --owner=0 --group=0 --numeric-owner --mtime='2026-01-01 00:00Z' -C "$HERE" -czf "$SRC" patches patches-vm files build.sh
printf '%s\n' "$SHA" > "$DIST/UPSTREAM_COMMIT"

SUM="$(sha256sum "$OUT" | cut -d' ' -f1)"
echo "version: $VERSION"
echo "archive: $OUT"
echo "sha256:  $SUM"
echo "source:  $SRC ($(sha256sum "$SRC" | cut -d' ' -f1))"

if [ "${1:-}" = "--write-lock" ]; then
  node -e '
    const fs = require("fs"); const [lock, version, sha, repo, commit, srcSha] = process.argv.slice(1);
    const cur = JSON.parse(fs.readFileSync(lock, "utf8"));
    // `url` và `source.url` do người triển khai điền sau khi tải gói lên bucket; ở đây chỉ ghi phần tính được.
    const same = cur.version === version;
    const next = { ...cur, version, sha256: sha, url: same ? cur.url ?? null : null, upstream: { url: repo.replace(/\.git$/, ""), commit }, source: { url: same ? cur.source?.url ?? null : null, sha256: srcSha } };
    fs.writeFileSync(lock, JSON.stringify(next, null, 2) + "\n");
  ' "$LOCK" "$VERSION" "$SUM" "$REPO" "$SHA" "$(sha256sum "$SRC" | cut -d' ' -f1)"
  echo "đã ghi $LOCK"
fi
