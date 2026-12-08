#!/usr/bin/env bash
# Biên dịch JrInspector.java của api (không đụng vào api/) cùng JrInspectMain rồi kiểm các file project JSON.
#   bash inspect-project.sh <file.json>...
# Cần JDK 17+ và jar Jackson (tìm trong cache Gradle: GRADLE_USER_HOME hoặc ~/.gradle; đặt JACKSON_DIR nếu để chỗ khác).
# Mã thoát: 0 = mọi file được chấp nhận; 1 = có file bị JrInspector từ chối hoặc lỗi biên dịch/chạy (LÀ LỖI THẬT);
#           3 = thiếu bộ công cụ (không có java/javac hoặc không đủ jar Jackson cùng phiên bản): run-check.cjs chỉ bỏ qua đúng mã này.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API="$HERE/../../../api/src/main/java/com/moovpark/moovapp/content/JrInspector.java"
MISSING=3
command -v java >/dev/null && command -v javac >/dev/null || { echo "thiếu java/javac" >&2; exit $MISSING; }
[ -f "$API" ] || { echo "thiếu $API" >&2; exit 1; }
ROOT="${JACKSON_DIR:-${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2}"
[ -d "$ROOT" ] || { echo "thiếu thư mục jar Jackson: $ROOT (đặt GRADLE_USER_HOME hoặc JACKSON_DIR)" >&2; exit $MISSING; }
jar() { find "$ROOT" -name "$1-$2.jar" 2>/dev/null | sort | head -1; }
# Ba jar PHẢI cùng phiên bản: lấy phiên bản databind cao nhất mà core cùng số và annotations cùng số
# (annotations phát hành dạng 2.21 cho 2.21.x nên chấp nhận cả số rút gọn).
CP=""
for v in $(find "$ROOT" -name 'jackson-databind-2*.jar' ! -name '*sources*' 2>/dev/null | sed -E 's|.*/jackson-databind-(.*)\.jar|\1|' | sort -Vu | sort -Vr); do
  d="$(jar jackson-databind "$v")"; c="$(jar jackson-core "$v")"
  a="$(jar jackson-annotations "$v")"; [ -n "$a" ] || a="$(jar jackson-annotations "${v%.*}")"
  if [ -n "$d" ] && [ -n "$c" ] && [ -n "$a" ]; then CP="$c:$d:$a"; echo "jackson $v" >&2; break; fi
done
[ -n "$CP" ] || { echo "không có bộ jar Jackson core/databind/annotations cùng phiên bản trong $ROOT" >&2; exit $MISSING; }
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
javac -cp "$CP" -d "$OUT" "$API" "$HERE/JrInspectMain.java"
java -cp "$OUT:$CP" JrInspectMain "$@"
