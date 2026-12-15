# COMPANY ERP PRO

Hệ thống quản trị doanh nghiệp đa công ty / đa chi nhánh / đa cửa hàng Shopify, kiến trúc **Modular Monolith**.

| Thành phần | Công nghệ |
|---|---|
| Backend | Java 21, Spring Boot 4.1.3, Spring Modulith 2.1.3, Spring Security 7, Spring Data JPA / Hibernate 7, Flyway, Spring Session (Redis), springdoc OpenAPI |
| Frontend | Next.js 16.4 (App Router, Cache Components), React 19, TypeScript strict, Tailwind CSS 4, shadcn/ui (Radix), TanStack Query 5 / Table 9, React Hook Form + Zod 4, Recharts, lucide |
| Hạ tầng | PostgreSQL 18, Redis 8, MinIO (S3), Caddy (HTTPS), Prometheus, Docker Compose, GitHub Actions |

**Trạng thái:** Phase 1 (Foundation), Phase 2 (HRM & Projects), Phase 3 (Shopify & Commerce — đã kết nối và đồng bộ shop thật 2026-12-01) và Phase 4 (Inventory & Procurement) đã hoàn thành và được kiểm thử. Xem [docs/PROGRESS.md](docs/PROGRESS.md) và [docs/TEST_REPORT.md](docs/TEST_REPORT.md).

Dự án gồm **2 repository** đặt cạnh nhau trong cùng thư mục cha:

```
<thư mục cha>/
├─ erp-backend/    (repo này) Spring Boot API, hạ tầng triển khai, tài liệu
│  ├─ src/         com.company.erp.shared + modules/{identity,company,access,audit,analytics,organization,
│  │               employees,attendance,leave,payroll,kpi,projects,tasks,stores,shopify,products,customers,sales,
│  │               inventory,procurement,workflow}
│  ├─ infrastructure/  docker/Caddyfile, monitoring/prometheus.yml, backup/*.ps1
│  ├─ scripts/     setup-env.ps1, dev-api.ps1
│  ├─ docs/        PROGRESS, ARCHITECTURE, DATABASE, API, TEST_REPORT
│  ├─ docker-compose.yml  (build frontend từ ../erp-frontend; đổi bằng biến ERP_FRONTEND_DIR)
│  └─ .github/workflows/ci.yml
└─ erp-frontend/   repo Next.js (src/app, features, components, providers, lib, types, e2e)
```

## Chạy trên Windows 11

### Yêu cầu
- **Docker Desktop** (WSL 2 backend) — đang chạy
- **JDK 21** (`java -version`) — Maven không cần cài, dùng `mvnw.cmd`
- **Node.js 24+** và npm
- PowerShell 5.1+ (có sẵn)

### 1. Tạo file bí mật `.env`
```powershell
powershell -ExecutionPolicy Bypass -File scripts\setup-env.ps1 -AdminEmail admin@congty.vn
```
Script sinh mật khẩu DB/Redis, khóa mã hóa AES-256 (`ERP_ENCRYPTION_KEY`) và mật khẩu khởi tạo của Super Admin vào `.env` (không commit file này). **Sao lưu `ERP_ENCRYPTION_KEY` cùng với database** — mất khóa thì không giải mã được bí mật MFA.

### 2a. Chạy chế độ phát triển (khuyến nghị)
```powershell
docker compose up -d postgres redis
```
```powershell
powershell -ExecutionPolicy Bypass -File scripts\dev-api.ps1
```
API chạy ở `http://localhost:8080` (actuator `:8081`). Nếu cổng 8080 bận: `scripts\dev-api.ps1 -Port 8090 -ManagementPort 8091`.

Terminal khác:
```powershell
cd ..\erp-frontend; npm install; $env:ERP_API_URL="http://localhost:8080"; npm run dev
```
Mở `http://localhost:3000` → đăng nhập bằng `ERP_BOOTSTRAP_ADMIN_EMAIL` / `ERP_BOOTSTRAP_ADMIN_PASSWORD` trong `.env` → hệ thống bắt buộc đổi mật khẩu → vào **Quản trị hệ thống › Quản lý công ty** để tạo công ty đầu tiên.

**Phase 2:** sau khi tạo công ty, vào **Công ty › Phòng ban** và **Nhân sự › Hồ sơ nhân viên**; liên kết nhân viên với tài khoản để người đó dùng **Nhân sự › Cổng nhân viên** (chấm công, nghỉ phép, phiếu lương, KPI). Dự án ở **Công việc & Dự án**.

**Phase 4:** **Sản phẩm & Kho › Kho hàng** (tạo kho) → **Sản phẩm** (sản phẩm nội bộ, SKU, danh mục) → **Nhập / xuất kho** (nhập, xuất, chuyển, điều chỉnh, kiểm kê) → **Tồn kho** / **Sổ kho**. Mua hàng: **Nhà cung cấp & Mua hàng › Nhà cung cấp** (bảng giá) → **Đề nghị mua hàng** (gửi duyệt, người khác duyệt) → **Đơn mua hàng** (phát hành, nhận hàng vào kho, ghi nhận thanh toán). Giữ hàng / giao đơn Shopify từ kho: mở đơn ở **CRM & Kinh doanh › Đơn hàng**.

Swagger UI (dev): `http://localhost:8080/swagger-ui.html`.

### 2b. Chạy toàn bộ bằng Docker (giống production)
```powershell
docker compose --profile app --profile proxy up -d --build
```
Truy cập `https://localhost` (Caddy dùng CA nội bộ cho `localhost`; đặt biến `ERP_DOMAIN` là tên miền thật để có chứng chỉ Let's Encrypt). Giám sát: thêm `--profile monitoring` → Prometheus `http://localhost:9090`.

### 3. Kiểm thử
```powershell
.\mvnw.cmd verify          # unit + integration (Testcontainers, cần Docker) + Modulith
```
```powershell
cd ..\erp-frontend; npm run typecheck; npm run lint; npm test; npm run build
```
E2E (cần stack đang chạy và Super Admin đã đổi mật khẩu):
```powershell
cd ..\erp-frontend; $env:E2E_ADMIN_EMAIL="admin@congty.vn"; $env:E2E_ADMIN_PASSWORD="<mật khẩu hiện tại>"; npx playwright install chromium; npm run test:e2e
```

### 4. Sao lưu / khôi phục
```powershell
powershell -File infrastructure\backup\backup.ps1
```
```powershell
powershell -File infrastructure\backup\restore.ps1 -File erp-YYYYMMDD-HHMMSS.dump
```

### 5. Kết nối Shopify (Phase 3)
Cần (chưa có thì màn hình Cửa hàng hiển thị **BLOCKED** và nút kết nối bị khóa):
1. Một ứng dụng trong **Shopify Dev Dashboard** (client ID / client secret) và một **development store** để thử.
2. Một URL **HTTPS public** trỏ tới hệ thống (Caddy với tên miền thật, hoặc tunnel khi phát triển).
3. Trong cấu hình app: redirect URI `https://<public>/api/v1/shopify/oauth/callback`; webhook tuân thủ (`compliance_topics = ["customers/data_request", "customers/redact", "shop/redact"]`, `uri = "https://<public>/api/v1/shopify/webhooks"`); dùng **expiring offline token**.
4. Thêm vào `.env` rồi khởi động lại API:
```
ERP_SHOPIFY_CLIENT_ID=...
ERP_SHOPIFY_CLIENT_SECRET=...
ERP_SHOPIFY_REDIRECT_URI=https://<public>/api/v1/shopify/oauth/callback
ERP_SHOPIFY_WEBHOOK_BASE_URL=https://<public>
```
Sau đó: **Shopify Stores › Cửa hàng › Kết nối Shopify** → nhập `ten-shop.myshopify.com` → cấp quyền trên Shopify → hệ thống tự đồng bộ toàn bộ rồi gia tăng theo chu kỳ.

## Bảo mật (tóm tắt)
Session phía server trong Redis + cookie `ERP_SESSION` (HttpOnly, SameSite=Lax, Secure ở prod), CSRF double-submit, MFA TOTP (RFC 6238) + mã khôi phục, BCrypt, khóa tài khoản sau 5 lần sai, rate limit Redis, RBAC + phân quyền theo tài nguyên (chi nhánh), cô lập tenant kiểm tra trên **mọi** request, chống leo thang đặc quyền, nhật ký kiểm toán append-only (trigger DB), bí mật mã hóa AES-256-GCM. Chi tiết: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
