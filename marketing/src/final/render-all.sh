#!/usr/bin/env bash
# Build trang tự chứa rồi render PNG cho mọi kích thước. Chạy từ thư mục marketing: bash src/final/render-all.sh [hero|og|post]
set -e
targets=${@:-hero og post}
for t in $targets; do
  case $t in
    hero) src=hero; out=hero-1920x1080; w=1920; h=1080;;
    og)   src=hero-1200x630; out=hero-1200x630; w=1200; h=630;;
    post) src=hero-1080x1350; out=hero-1080x1350; w=1080; h=1350;;
  esac
  python3 src/final/build.py "src/final/$src.html" "final/$src.html" >/dev/null
  node src/final/render.mjs "final/$src.html" "output/final/$out.png" "$w" "$h" 2
done
