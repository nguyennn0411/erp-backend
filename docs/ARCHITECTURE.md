# Kiến trúc — Company ERP Pro

_Cập nhật: Phase 1 (2026-11-29)_

## 1. Tổng quan

```
Browser ──HTTPS──> Caddy ──> Next.js (web:3000) ──rewrite /api/*──> Spring Boot (api:8080) ──> PostgreSQL 18
                                                                          │                └──> Redis 8 (sessions, rate limit)
                                                                          └─ :8081 actuator (internal only) <── Prometheus
```

- Trình duyệt chỉ nói chuyện với **một origin**. Next.js proxy `/api/*` sang API (`next.config.ts › rewrites`), nên cookie phiên là first-party và không cần CORS ở luồng chuẩn (vẫn có CORS allowlist cho trường hợp khác origin).
- Frontend là "client-rendered admin app": mọi dữ liệu nghiệp vụ được tải qua TanStack Query từ API thật. Không có dữ liệu giả.

## 2. Backend: Modular Monolith (Spring Modulith)

Phát hiện module tùy biến (`shared/config/ModuleDetectionStrategy`, cấu hình `spring.modulith.detection-strategy`): `com.company.erp.shared` + mỗi package con của `com.company.erp.modules`. `ModularityTest` chạy `ApplicationModules.verify()` (không vòng phụ thuộc, không truy cập package nội bộ của module khác) và sinh sơ đồ PlantUML vào `target/modulith-docs`.

| Module | Trách nhiệm | API công khai (package gốc) | Phụ thuộc |
|---|---|---|---|
| `shared` (OPEN) | Security config, `AccessControl` port, `TenantContext`, lỗi RFC 9457, phân trang, `AuditEvent`/`AuditPublisher`, `SecretEncryptor` (AES-GCM), `RateLimiter` (Redis), `BaseEntity` | tất cả | — |
| `identity` | Tài khoản, mật khẩu, đăng nhập 2 bước, MFA TOTP + recovery codes, phiên, quản trị tài khoản nền tảng | `UserDirectory` | shared |
| `company` | Công ty (tenant), cấu hình, chi nhánh | `CompanyDirectory`, `CompanyCreatedEvent`, `BranchDeletedEvent` | shared |
| `access` | Danh mục quyền, vai trò, thành viên, gán vai trò theo phạm vi, xác thực tenant mỗi request, `PermissionEvaluator` | `MemberStatistics` | shared, identity, company |
| `audit` | Ghi & truy vấn nhật ký append-only, xuất CSV | `AuditQueries` | shared |
| `organization` | Phòng ban (cây), chức danh, phân quyền theo phòng ban (gồm phòng ban con) | `OrganizationDirectory`, `DepartmentAccess` | shared, access, company |
| `employees` | Hồ sơ nhân viên (thông tin công việc + thông tin nhạy cảm mã hóa), tự phục vụ, sơ đồ tổ chức | `EmployeeDirectory`, `EmployeeAccess` | shared, organization, access, company |
| `attendance` | Lịch làm việc, ngày lễ, chấm công vào/ra, chấm công thủ công | `WorkCalendar`, `AttendanceStatistics` | shared, employees, company |
| `leave` | Loại nghỉ, đơn nghỉ, phê duyệt, số ngày phép | `LeaveDirectory` | shared, employees, attendance, company, access |
| `payroll` | Lương nhân viên, chính sách thuế/BH, kỳ lương, phiếu lương | `PayrollStatistics` | shared, employees, attendance, leave, company, access |
| `kpi` | Mục tiêu KPI, cập nhật tiến độ, chấm điểm | — | shared, employees, access |
| `projects` | Dự án, thành viên dự án, mốc, quyền theo dự án | `ProjectDirectory` | shared, access, organization |
| `tasks` | Công việc, công việc con, checklist, phụ thuộc, bình luận, lịch sử, Kanban | `TaskStatistics` | shared, projects, access |
| `stores` | Cửa hàng (kênh bán), trạng thái kết nối, phạm vi quyền STORE | `StoreDirectory` | shared |
| `products` | Danh mục sản phẩm nội bộ + niêm yết theo cửa hàng, ghép theo SKU | `ProductCatalog` | shared, stores |
| `customers` | CRM khách hàng, liên kết khách theo cửa hàng, gộp theo email, xóa dữ liệu theo yêu cầu | `CustomerImport` | shared, stores |
| `sales` | Đơn hàng đồng bộ (chỉ đọc), thống kê bán hàng | `SalesImport`, `SalesStatistics` | shared, stores, customers, products |
| `shopify` | OAuth, token có hạn + rotation, GraphQL client (throttle/retry), webhook, job nền, đồng bộ | — | shared, stores, products, customers, sales, company |
| `analytics` | Dashboard từ dữ liệu thật | — | shared, access, company, audit, employees, attendance, leave, payroll, projects, tasks, sales |

**Không vòng phụ thuộc:** `company` cần kiểm tra quyền nhưng không phụ thuộc `access` — nó dùng interface `shared.security.AccessControl` mà `access` cài đặt. Ngược lại, `access` phản ứng với `CompanyCreatedEvent` (đồng bộ, cùng transaction) để tạo 12 vai trò hệ thống + thành viên Owner, nên một công ty không bao giờ tồn tại mà thiếu chủ sở hữu.

Bố cục nội bộ module: `api/` (controller + DTO record), `application/` (service, transaction, phân quyền), `domain/` (entity JPA), `repository/`. Controller không chứa nghiệp vụ; entity không bao giờ được trả trực tiếp (DTO record riêng).

## 3. Kiến trúc xác thực & phiên

Lựa chọn: **session phía server (Spring Session Redis, repository `indexed`)**, không dùng JWT.

- Lý do: thu hồi tức thời (đổi mật khẩu → hủy mọi phiên khác; Super Admin vô hiệu hóa tài khoản → hủy toàn bộ phiên), không lộ token cho JavaScript, mở rộng ngang được vì phiên ở Redis.
- Cookie `ERP_SESSION`: HttpOnly, SameSite=Lax, Secure (prod), cấu hình tường minh trong `SessionCookieConfig` (không phụ thuộc servlet container).
- CSRF: `csrf.spa()` — cookie `XSRF-TOKEN` (đọc được bởi JS) + header `X-XSRF-TOKEN`. Frontend tự lấy token qua `GET /api/v1/auth/csrf` khi thiếu.
- Đăng nhập 2 bước: `POST /auth/login` → nếu bật MFA, phiên chỉ giữ marker `MfaPending` (5 phút, tối đa 5 lần nhập sai), **chưa** có principal; `POST /auth/mfa/verify` mới tạo phiên xác thực. Session id được xoay (chống fixation).
- MFA: TOTP RFC 6238 (SHA1/30s/6 số, cửa sổ ±1), chống replay bằng `mfa_last_used_step`; secret mã hóa AES-256-GCM; 10 recovery code (SHA-256, dùng 1 lần).
- Mật khẩu: BCrypt (DelegatingPasswordEncoder, tự nâng cấp hash), chính sách 12–128 ký tự, có chữ và số, không chứa tên email. Tài khoản do admin tạo / bootstrap bắt buộc đổi mật khẩu — **chặn ở backend** (`PasswordChangeRequiredInterceptor`).
- Chống brute force: khóa 15 phút sau 5 lần sai (DB) + rate limit Redis theo IP và theo tài khoản; rate limit API toàn cục theo IP. Phản hồi không phân biệt email tồn tại hay không (có cân bằng thời gian BCrypt).

## 4. Đa công ty & phân quyền

- **Tenant được chọn bằng header `X-Company-Id`**. `TenantInterceptor` (module access) kiểm tra trên **mọi request**: công ty ACTIVE, người dùng có membership ACTIVE (hoặc là Super Admin), chính sách `require_mfa` của công ty; rồi nạp _grants_ (quyền × phạm vi) **chỉ của công ty đó** vào `TenantContext`. Thu hồi thành viên/tạm khóa có hiệu lực ngay ở request kế tiếp.
- `company_id` **không bao giờ** đọc từ body. Mọi repository nghiệp vụ lọc theo `company_id` (`findByIdAndCompanyId`) → ID của tenant khác trả **404** (chống IDOR).
- **RBAC + resource-level:** quyền `resource:action` (read/create/update/delete/approve/export/manage; `manage` bao hàm mọi action). Vai trò thuộc từng công ty; gán vai trò với phạm vi `COMPANY`, `BRANCH`, `DEPARTMENT` hoặc `PROJECT` (STORE/WAREHOUSE kích hoạt ở Phase 3–4). Module sở hữu tài nguyên phạm vi cung cấp `ScopeTargetValidator` (port trong shared) để access kiểm tra phạm vi mà không phụ thuộc ngược; xóa phòng ban/dự án phát `ScopedResourceDeletedEvent` để gỡ gán vai trò. Ví dụ: Trưởng chi nhánh chỉ thấy/sửa chi nhánh của mình; Trưởng phòng gán theo phòng ban "Kinh doanh" quản lý cả "Kinh doanh / Miền Bắc".
- Kiểm tra quyền nằm ở **application service** (`access.require(...)`), không dựa vào ẩn menu. UI chỉ ẩn nút cho trải nghiệm.
- **Chống leo thang đặc quyền** (`PermissionGuard`): chỉ được cấp/thu hồi vai trò chứa quyền mà bản thân có ở phạm vi công ty. Vai trò OWNER bất biến; công ty luôn phải còn ≥1 Owner hoạt động.
- 13 vai trò: Super Admin (cờ toàn nền tảng) + 12 vai trò hệ thống mỗi công ty (Owner, CEO, Department/Project/HR/Finance/Sales/Warehouse Manager, Accountant, Employee, Auditor, Guest). Template chỉ tham chiếu quyền của module đã tồn tại; phase sau bổ sung quyền bằng migration.
- **Defence in depth ở DB:** trigger chặn gán vai trò của công ty khác; CHECK scope; audit log append-only.

## 5. Quy ước API

- Prefix `/api/v1`. JSON. Thành công: resource/DTO trực tiếp; danh sách: `{items,page,size,totalElements,totalPages}` (page bắt đầu từ 0, size ≤ 100, sort theo allowlist `field,asc|desc`).
- Lỗi: RFC 9457 `application/problem+json` với `code` ổn định (frontend dịch theo `errors.<code>`), `errors[]` cho lỗi field, `details` khi cần. Không bao giờ trả stacktrace.
- Optimistic locking: các lệnh cập nhật gửi `version`; lệch phiên bản → `409 CONCURRENT_MODIFICATION`.

## 6. Audit

Module phát `AuditEvent` qua `AuditPublisher` → `AuditService` ghi **cùng transaction** (rollback nghiệp vụ thì không có log giả). Ghi IP, user-agent, actor, company, before/after (không bao giờ chứa mật khẩu/token/lương). Bảng có trigger chặn UPDATE/DELETE. Xuất CSV có chống CSV/formula injection và BOM UTF-8.

## 7. Frontend

- `providers/session-provider.tsx`: phiên, danh sách công ty, công ty đang chọn (localStorage, xác thực lại với API), quyền hiệu lực. Mọi query dữ liệu công ty dùng key `["c", companyId, ...]`; đổi công ty → `removeQueries(["c"])` để không thể hiển thị dữ liệu công ty cũ.
- `lib/api.ts`: fetch wrapper (CSRF, `X-Company-Id`, parse problem+json → `ApiError`, 401 → về /login).
- `lib/i18n`: từ điển `vi` (mặc định) / `en` (fallback vi), chuyển ngôn ngữ không reload.
- UI: sidebar 13 nhóm (nhóm chưa triển khai hiển thị khóa + Phase dự kiến, không có trang giả), topbar (company switcher, Ctrl+K global search trên dữ liệu thật, theme, ngôn ngữ, user menu), breadcrumbs, DataTable (TanStack Table v9, sort/pagination phía server, chọn nhiều + bulk action), skeleton, empty/error state, toast, confirm dialog. Light/Dark/System, responsive (sidebar dạng Sheet trên mobile).

## 8. Vận hành

Docker Compose (profiles `app`, `proxy`, `monitoring`, `storage`), Caddy HTTPS + HSTS, actuator chỉ ở cổng nội bộ 8081 (health/readiness/prometheus/modulith), structured logging ECS ở profile `prod`, `ddl-auto=validate` (Flyway sở hữu schema), backup/restore `pg_dump` script, CI GitHub Actions (API verify, web typecheck/lint/test/build, E2E trên compose).

## 9. Phase 2 — HRM & Projects

- **Nhân viên ≠ tài khoản:** hồ sơ nhân viên có thể liên kết với một thành viên công ty (`user_id`) để dùng Cổng nhân viên. "Self" là khái niệm tường minh (`EmployeeAccess.isSelf`), không phải quyền ngầm.
- **Ba tầng dữ liệu nhân sự:** thông tin công việc (`employee:*`, theo phòng ban), thông tin cá nhân nhạy cảm (`employee_private:*`, CCCD/số tài khoản mã hóa AES-256-GCM), lương (`payroll:*`, module riêng, chỉ phạm vi công ty). Vai trò HR mặc định **không** có quyền lương.
- **Phê duyệt:** đơn nghỉ do người có `leave:approve` của phòng ban nhân viên duyệt, không tự duyệt đơn của mình; kỳ lương: người gửi duyệt không thể duyệt (tách biệt nhiệm vụ). Phê duyệt tập trung (Approval Center) ở Phase 5.
- **Tính lương:** `PayrollCalculator` thuần (BigDecimal, HALF_UP theo số lẻ của tiền tệ). Ngày công: "đủ công trừ nghỉ không lương" hoặc "theo chấm công + nghỉ có lương", tỷ lệ theo ngày vào/nghỉ việc trong kỳ. Thuế/BH lấy từ chính sách công ty (giá trị mặc định cần kế toán xác nhận).
- **Dự án:** vai trò hiệu lực = max(vai trò thành viên dự án, quyền RBAC công ty/phạm vi dự án). VIEWER xem + bình luận; MEMBER tạo việc, làm việc được giao/tự tạo (TODO ↔ IN_PROGRESS ↔ IN_REVIEW); MANAGER hoàn thành, hủy, mở lại. Không hoàn thành khi còn phụ thuộc hoặc công việc con đang mở. Dự án đã đóng chỉ đọc.
- **Kanban:** kéo thả HTML5 + menu "Chuyển sang" (bàn phím/thiết bị cảm ứng); API `POST /tasks/{id}/move` đổi trạng thái (theo luật chuyển) và sắp xếp lại cột phía server.
- Đính kèm tệp cho công việc chờ phân hệ Tài liệu/S3 (Phase 6) — UI ghi rõ.

## 10. Phase 3 — Shopify & Commerce

- **Luồng kết nối:** UI gọi `POST /shopify/oauth/start` (cần `store:manage`) → chuyển trình duyệt sang `https://{shop}/admin/oauth/authorize` → Shopify chuyển về `GET /api/v1/shopify/oauth/callback` (qua proxy `/api` của web, cùng origin nên cookie phiên đi kèm) → kiểm tra state/HMAC/shop/timestamp → đổi code lấy token **có hạn** → lưu mã hóa → xếp job FULL_SYNC (+ REGISTER_WEBHOOKS nếu có URL public) **trong cùng transaction** → chuyển về trang cửa hàng.
- **Token có hạn & rotation:** access ~1h, refresh ~90 ngày; `TokenService` refresh trước hạn 60s dưới `SELECT … FOR UPDATE` trên dòng kết nối, lưu cặp mới trước khi dùng; 401 từ Admin API → refresh 1 lần rồi thử lại.
- **Job nền (DB queue):** `sync_jobs` (QUEUED/RUNNING/SUCCEEDED/FAILED/CANCELLED). Worker `@Scheduled` claim bằng `FOR UPDATE SKIP LOCKED`, mỗi job có `locked_until` (worker chết → tự xếp lại), lỗi retryable → backoff mũ (30s…30 phút, tối đa 5 lần), lỗi xác thực → không retry, cửa hàng ERROR. Bộ lập lịch xếp INCREMENTAL_SYNC theo `sync_interval_minutes`. Tắt bằng `ERP_JOBS_ENABLED=false` (vd khi chạy nhiều bản sao chỉ cần một bản chạy lập lịch — SKIP LOCKED vẫn đảm bảo không chạy trùng).
- **Webhook:** endpoint công khai, bỏ CSRF, xác thực bằng HMAC trên byte thô; bản ghi `shopify_webhook_events` unique `webhook_id` = khóa idempotency; xử lý ở worker: đọc lại tài nguyên qua GraphQL (trạng thái hiện tại), nên giao trùng/lệch thứ tự không gây sai dữ liệu. Payload chứa PII chỉ giữ cho webhook tuân thủ và bị xóa sau khi xử lý.
- **Ghép dữ liệu đa cửa hàng:** biến thể theo SKU (unique/công ty), khách theo email (unique/công ty); bản ghi ERP không bị ghi đè khi đồng bộ, chỉ bổ sung chỗ trống. Niêm yết/đơn hàng giữ id Shopify (GID) unique theo cửa hàng → đồng bộ lại là upsert.
- **Kiểm thử:** `support/FakeShopify` là HTTP server trong tiến trình test (token endpoint + GraphQL) với lỗi có chủ đích (throttle, 500, token hết hạn); không dùng trong production. Kết nối thật đã xác minh với một shop thật ngày 2026-12-01 (xem TEST_REPORT).

## 11. Phase 4 — Inventory & Procurement

- **Module mới:** `inventory` (kho, tồn, sổ kho, chứng từ, kiểm kê, giữ hàng, giao hàng) và `procurement` (nhà cung cấp, đề nghị mua, đơn mua, nhận hàng, thanh toán, đánh giá). Phụ thuộc một chiều: `procurement → inventory → sales/products/company`; procurement chỉ dùng API công khai `InventoryLedger` (nhận hàng), inventory dùng `OrderLookup` của sales (đọc dòng đơn) và nghe `OrderCancelledEvent`. Spring Modulith verify: 20 module, không vòng phụ thuộc.
- **StockLedger — điểm ghi tồn duy nhất.** Mỗi thay đổi tồn: (1) bỏ qua nếu khóa idempotency đã có bút toán; (2) `INSERT … ON CONFLICT DO NOTHING` tạo dòng tồn nếu thiếu rồi `SELECT … FOR UPDATE` + `refresh` (không dùng giá trị cũ trong persistence context); (3) áp dụng và kiểm tra chính sách: xuất không vượt **khả dụng = tồn thực − đang giữ** trừ khi kho cho phép tồn âm; giữ hàng không bao giờ vượt khả dụng; kiểm kê là sự thật vật lý nên được cắt vào hàng giữ nhưng không xuống dưới 0; (4) ghi `stock_movements` (tồn sau, giá vốn sau) trong cùng transaction. Unique `(company_id, idempotency_key)` là chốt chặn cuối cho race.
- **Giá vốn:** bình quân gia quyền di động theo (kho, biến thể), tiền tệ gốc của công ty, 4 chữ số, HALF_UP. Nhập: `(tồn×BQ + SL×giá)/(tồn+SL)` (tồn ≤ 0 → lấy giá mới); xuất / chuyển / bán: theo BQ hiện tại; chuyển kho mang giá vốn sang kho đích. Giá trị tồn = tồn dương × BQ. Đơn mua ngoại tệ: giá vốn = đơn giá × tỷ giá nhập lúc nhận hàng (lưu trên `purchase_receipts`) — **không bao giờ cộng gộp tiền tệ khác nhau** (công nợ, chi tiêu NCC đều tách theo tiền tệ).
- **Idempotency phía client:** chứng từ kho, nhận hàng và giao hàng nhận `requestId` (UI sinh UUID mỗi lần gửi form); lặp lại cùng `requestId` trả về kết quả lần đầu. Khóa bút toán: `DOC:{chứng từ}:{biến thể}[:OUT|:IN]`, `FUL:{lần giao}:{dòng đơn}`.
- **Trạng thái & đồng thời:** đề nghị / đơn mua được khóa dòng (`PESSIMISTIC_WRITE`) khi chuyển trạng thái, nhận hàng, thanh toán; sửa bản nháp dùng optimistic `version`. Máy trạng thái nằm trong entity (`PurchaseRequest`, `PurchaseOrder`), trả `INVALID_STATUS` khi sai thứ tự.
- **Phân quyền theo kho:** `ScopeTargetValidator` cho WAREHOUSE (gán vai trò theo kho). Danh sách tồn / chứng từ / sổ kho lọc theo các kho được phép; thao tác kiểm tra quyền tại kho cụ thể (chuyển kho: cả 2 kho). Nhận hàng cần `purchase_order:update` **và** `inventory:create` tại kho nhận; thanh toán cần `purchase_order:approve`; duyệt đề nghị cần `purchase_request:approve` và người duyệt khác người đề nghị.
- **Số chứng từ:** `DocumentNumbers` (shared) — upsert nguyên tử trên `document_sequences` theo (công ty, loại, năm): `GRN/GIN/TRF/ADJ/CNT-2026-00001`, `PR-…`, `PO-…`, `FUL-…`; chạy trong transaction của nghiệp vụ.

## 12. Tự fulfill đơn cửa hàng

- **Sở hữu dữ liệu:** công đoạn xử lý (`order_work`) thuộc module `sales` (dữ liệu ERP về đơn); lần gửi hàng thuộc `inventory` (có thể không trừ kho); đẩy lên Shopify thuộc `shopify`. Phụ thuộc: `shopify → inventory → sales` (không vòng).
- **Đồng bộ đơn:** mỗi lần nhập đơn tính chữ ký dòng hàng; khác chữ ký khi đơn đã bắt đầu làm → cờ CHANGED_AFTER_START; đơn bị hủy khi đã bắt đầu → CANCELLED + cờ; Shopify báo FULFILLED → SHIPPED. Hạn gửi = ngày đặt + `stores.handling_days`.
- **Dữ liệu được bảo vệ:** `ShopifyClient` chấp nhận phản hồi có lỗi chỉ trỏ vào trường dữ liệu khách hàng (`shippingAddress`, `customer`, …) và dùng phần dữ liệu còn lại; lỗi `ACCESS_DENIED` khác → `ShopifyApiException(ACCESS_DENIED)` không retry.
- **Đẩy fulfillment:** `FulfillmentService.ship` ghi lần gửi, đặt `shopify_status = PENDING`, phát `ShipmentRecordedEvent` **đồng bộ trong transaction**; `ShopifyFulfillmentPusher` xếp job FULFILL (`reference_id` = lần gửi) cùng transaction → không mất lần gửi nào. Job: đọc `order.fulfillmentOrders` (OPEN / IN_PROGRESS), phân bổ số lượng theo `remainingQuantity` của từng dòng (không bao giờ vượt phần còn mở → job lặp / đơn đã fulfill tay không tạo trùng), gọi `fulfillmentCreate` (`trackingInfo`, `notifyCustomer`), ghi `shopify_fulfillment_id`. Thất bại cuối cùng → `shopify_status = FAILED` + lỗi; người dùng gửi lại sau khi cấp quyền.
- **Scope:** mặc định thêm `read/write_merchant_managed_fulfillment_orders`; kết nối hiện `missingScopes` (write_x bao hàm read_x) để UI yêu cầu cấp lại quyền (OAuth lại cho cùng cửa hàng).
- **Địa chỉ public cố định:** service `tunnel` (cloudflared, profile `tunnel`) chạy named tunnel bằng `CLOUDFLARE_TUNNEL_TOKEN`, hostname trỏ `http://web:3000` — không mở cổng ra Internet.

## 13. Quy trình vận hành (module `workflow`)

- Phụ thuộc một chiều: `workflow → products / attendance (lịch làm việc) / access / company`; không dùng chung với module `tasks` (khác trạng thái và luật duyệt).
- **KPI & SLA:** `WorkflowTaskService.record` ghi trạng thái việc sau mỗi thao tác vào `wf_task_events`. `MetricCalculator` đổi lịch sử việc, nhật ký QC và sự cố thành từng số đo; `WorkClock` chỉ đếm giờ làm việc theo lịch chấm công. Kết quả tính lại mỗi lần xem, không lưu sẵn; chỉ mục tiêu / trạng thái (`wf_metrics`) và số nhập tay (`wf_metric_logs`) được lưu. Tách khỏi module `kpi` (điểm nhân sự) và lương.
- **Nhập Excel:** `ExcelFile` đọc .xlsx bằng Apache POI (giới hạn 40 MB sau giải nén, 1000 dòng mỗi tab), nhận cột theo tên. `ImportService` dùng cùng quy tắc với màn hình; xem trước là nhập thật trong transaction rồi rollback.
- **Hai lớp quyền:** `workflow:read/update/manage` quyết định vào được màn hình nào; `wf_team_members` (vị trí, được QC, được duyệt) quyết định ai được kiểm việc nào.
- Máy trạng thái nằm trong `WorkflowTask` / `WorkflowProduct`; quy tắc liên đối tượng ở service; những gì DB giữ được có thêm CHECK. Thao tác trên việc khóa dòng việc, thay đổi C2 và tạo việc khóa dòng sản phẩm.
- API trả `actions` cho từng việc theo người đang xem; giao diện chỉ hiện đúng các nút đó và server kiểm tra lại khi thực hiện.
- **Bàn giao** khóa dòng việc trước khi gửi / nhận nên hai phòng xác nhận cùng lúc vẫn chỉ đóng việc một lần. Bản hiện tại của một phòng = lần gửi (`attempt`) lớn nhất theo việc + mã + phòng nhận.
- **Sự cố** chặn ở một chỗ (`IssueService.blocking`): gửi QC, QC, duyệt và nhận bàn giao đều hỏi nó. C3 đổi trạng thái thì `WorkflowProduct.c3Changed` tự hủy phê duyệt không còn đủ điều kiện.
- Trang Điều phối (`CoordinationService`) tính trực tiếp từ dữ liệu, không có bảng tổng hợp.
- Hạn chót là ngày lịch theo múi giờ công ty.
- **Thông báo:** `WorkflowNotifier` phát `NotificationEvent` (trong `shared`); module `notifications` lưu trong cùng transaction nên thao tác bị hủy thì không có tin. Module khác muốn báo chỉ cần phát event này và thêm nội dung cho `kind` ở giao diện. `ReminderService` chạy mỗi 10 phút, khóa chống trùng `daily:<ngày>` bảo đảm một tin mỗi ngày kể cả khi máy chủ tắt lúc 8:00; tắt bằng `ERP_JOBS_ENABLED=false`.
- **Báo quá hạn SLA:** `SlaAlertService` chạy mỗi 10 phút, dùng cùng phép tính với trang KPI & SLA (`MetricService.late`). `wf_sla_alerts` ghi lần quá hạn đã báo; `since` là lúc đồng hồ bắt đầu, nên vòng duyệt sau của cùng việc được báo lại. Ghi và gửi tin trong một transaction.
- Chuông hỏi máy chủ mỗi 30 giây khi tab đang hiện, nên phiên không hết hạn do không thao tác chừng nào tab còn mở trước mặt.
