# Moov App

Trung tâm tự tạo app học cho học sinh, không cần lập trình. Chạy độc lập với moovpark-backend: repo, DB, đăng nhập và deploy riêng.

Kế hoạch giai đoạn 1: `docs/MOOV_APP_GIAI_DOAN_1_PLAN.md` trong repo moovpark.

| Thư mục | Nội dung |
|---|---|
| `api/` | Spring Boot 3.4, Java 21, Flyway, Postgres 16 |
| `web/` | Next.js 16 App Router, Tailwind 4, next-intl (vi, en) |
| `infra/` | Docker Compose, Caddy (TLS wildcard), hướng dẫn dựng VM |

## Địa chỉ

| Host | Trang | Thư mục web |
|---|---|---|
| `app.moovpark.com` | Trang Moov, đăng ký trung tâm, `/moov-admin` | `web/src/app/platform/` |
| `<slug>.app.moovpark.com` | App học sinh | `web/src/app/t/[slug]/` |
| `<slug>.app.moovpark.com/admin` | Quản trị trung tâm, Studio | `web/src/app/t/[slug]/admin/` |
| `*/api/*` | API | `api/` |

`web/src/proxy.ts` đọc Host rồi viết lại đường dẫn vào thư mục tương ứng.

## Chạy ở máy dev

**API:**
```bash
docker compose -f infra/docker-compose.dev.yml up -d   # Postgres ở 127.0.0.1:5434
cd api && bash ./gradlew bootRun                        # http://localhost:8080/api/health
```

**Web:**
```bash
cd web && npm install
APP_DOMAIN=app.localhost npm run dev
```
Mở http://app.localhost:3000 (trang Moov) và http://abc.app.localhost:3000 (trung tâm `abc`).

## Kiểm tra

```bash
cd api && bash ./gradlew test                                 # Postgres nhúng, không cần Docker
cd web && npm run lint && npm run typecheck && npm run build
```

## Deploy

Xem `infra/README.md`. CI: `.github/workflows/api.yml`, `web.yml` chạy khi có PR hoặc push main. `deploy.yml` hiện chạy tay.
