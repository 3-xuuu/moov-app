#!/usr/bin/env bash
# Backup DB Moov App lên GCS mỗi ngày (plan mục 4.2, 4.12: hỏng VM thì mất tối đa 24 giờ dữ liệu).
# Chạy trên VM bằng cron của user moovpark (infra/README.md mục "Backup DB"). Deploy chép file này cạnh docker-compose.yml.
#
#   bash backup-db.sh               dump, kiểm tra, tải lên gs://$BACKUP_BUCKET/db/ (kèm các bản lần trước chưa tải được)
#   bash backup-db.sh --local-only  chỉ dump và kiểm tra. Thử ở máy dev (đường dẫn tuyệt đối: script cd vào thư mục của nó):
#                                   COMPOSE_FILE=$PWD/infra/docker-compose.dev.yml bash infra/backup-db.sh --local-only
#
# Log ghi cả ra $BACKUP_DIR/backup.log (cron không báo lỗi; xem log định kỳ). Thoát mã khác 0 khi dump hay tải lên lỗi.
# VM chỉ tạo và đọc được object, không xoá hay ghi đè (IAM ở infra/README.md bước 4); tên object có đuôi ngẫu nhiên để không
# ai chiếm trước tên của các ngày sau. Dump chứa SĐT và email học sinh ĐÃ MÃ HOÁ: khôi phục cần đúng MOOV_PII_KEY, khoá đó sao
# lưu riêng, không nằm trong backup này.
set -euo pipefail

# Cron chạy với PATH tối thiểu; gcloud trên image Ubuntu của GCP là snap ở /snap/bin.
export PATH="/snap/bin:/usr/local/bin:/usr/bin:/bin:$PATH"
# Tải song song nhiều phần (file lớn) cần quyền ghép và xoá object, VM không có: tải một luồng.
export CLOUDSDK_STORAGE_PARALLEL_COMPOSITE_UPLOAD_ENABLED=False

cd "$(dirname "$0")"

LOCAL_ONLY=false
if [[ "${1:-}" == "--local-only" ]]; then
  LOCAL_ONLY=true
fi

# Chỉ đọc đúng một biến trong .env: không `source` cả file (GCS_CREDENTIALS_JSON có ngoặc, nháy). Thiếu dòng thì dùng mặc định.
BUCKET="${BACKUP_BUCKET:-}"
if [[ -z "$BUCKET" && -f .env ]]; then
  BUCKET="$({ grep -E '^BACKUP_BUCKET=' .env || true; } | tail -n 1 | cut -d= -f2- | tr -d "'\"")"
fi
BUCKET="${BUCKET:-moov-app-backups}"

BACKUP_DIR="${BACKUP_DIR:-$HOME/backups}"
KEEP_LOCAL="${KEEP_LOCAL:-3}"
mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"
exec > >(tee -a "$BACKUP_DIR/backup.log") 2>&1

log() {
  echo "$(date -u +%Y-%m-%dT%H:%M:%SZ) $*"
}

# Một lượt mỗi lúc: chạy tay trùng giờ cron thì lượt sau dừng, không ghi chồng file.
exec 9>"$BACKUP_DIR/.lock"
if ! flock -n 9; then
  log "Đang có lượt backup khác chạy, dừng"
  exit 1
fi

STAMP="$(date -u +%Y-%m-%dT%H%MZ)-$(head -c 4 /dev/urandom | od -An -tx1 | tr -d ' \n')"
FILE="$BACKUP_DIR/moovapp-$STAMP.dump"
PARTIAL="$FILE.partial"

# Luôn chạy khi thoát: bỏ file dở, giữ KEEP_LOCAL bản mới nhất (kể cả bản chưa tải lên được) để đĩa chung với Postgres
# không bao giờ đầy vì backup.
cleanup() {
  rm -f "$PARTIAL"
  ls -1t "$BACKUP_DIR"/moovapp-*.dump 2>/dev/null | tail -n +"$((KEEP_LOCAL + 1))" | while read -r old; do
    rm -f "$old" "$old.uploaded"
  done
}
trap cleanup EXIT

log "Bắt đầu dump"
# -Fc: dạng nén, khôi phục chọn lọc được bằng pg_restore. pg_dump đọc một snapshot nhất quán, không khoá ghi của api.
docker compose exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -Fc "$POSTGRES_DB"' > "$PARTIAL"
# Đọc HẾT archive (cả dữ liệu, không chỉ mục lục như --list): file cụt khi đĩa đầy hay container chết giữa chừng thì lỗi ở đây.
docker compose exec -T db pg_restore -f /dev/null < "$PARTIAL"
mv "$PARTIAL" "$FILE"
chmod 600 "$FILE"
log "Dump xong: $FILE ($(du -h "$FILE" | cut -f1))"

if [[ "$LOCAL_ONLY" == true ]]; then
  log "Xong (chỉ trên máy)"
  exit 0
fi

# Tải bản vừa dump và mọi bản còn trên máy mà lần trước chưa tải lên được (lỗi mạng, GCS). gcloud dùng service account gắn với
# VM, không cần khoá trên máy.
failed=0
for dump in $(ls -1tr "$BACKUP_DIR"/moovapp-*.dump); do
  [[ -f "$dump.uploaded" ]] && continue
  name="$(basename "$dump")"
  if gcloud storage cp --quiet "$dump" "gs://$BUCKET/db/$name"; then
    touch "$dump.uploaded"
    log "Đã tải lên gs://$BUCKET/db/$name"
  elif gcloud storage ls "gs://$BUCKET/db/$name" > /dev/null 2>&1; then
    # Server đã nhận nhưng client báo lỗi (hết hạn chờ): đã có trên bucket. Thử tải lại cùng tên sẽ bị từ chối mãi (VM chỉ tạo
    # được object, không ghi đè được) và các dòng LỖI lặp lại che mất lỗi thật về sau.
    touch "$dump.uploaded"
    log "Báo lỗi nhưng $name đã có trên bucket: coi như đã tải lên"
  else
    failed=1
    log "LỖI: không tải lên được $name, lần sau thử lại"
  fi
done

if [[ "$failed" == 1 ]]; then
  exit 1
fi
log "Xong"
