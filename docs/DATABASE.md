# Database — PostgreSQL 18

_Cập nhật: Phase 3. Schema do Flyway sở hữu (`src/main/resources/db/migration`), Hibernate chỉ `validate`._

## Quy ước
- Khóa chính `uuid` (sinh ở ứng dụng), `created_at` / `updated_at` `timestamptz` (UTC), `version bigint` cho optimistic locking ở aggregate root.
- Dữ liệu thuộc công ty có `company_id` + FK `ON DELETE CASCADE`; mọi truy vấn nghiệp vụ lọc theo `company_id`.
- Không lưu tiền bằng float: tiền `numeric(19,2)` + mã tiền tệ ISO 4217 của kỳ lương, `BigDecimal` ở ứng dụng; số lượng KPI `numeric(19,4)`.
- Email lưu chữ thường (CHECK), unique.

## Migrations
| Version | File | Nội dung |
|---|---|---|
| V1 | `V1__identity.sql` | `users`, `user_recovery_codes` |
| V2 | `V2__company.sql` | `companies`, `branches` |
| V3 | `V3__access_control.sql` | `permissions` (+ seed 21 quyền), `roles`, `role_permissions`, `company_memberships`, `role_assignments`, trigger cô lập tenant |
| V4 | `V4__audit.sql` | `audit_logs` + trigger append-only |
| V5 | `V5__organization.sql` | `departments`, `positions`, unique `(company_id,id)` cho branches |
| V6 | `V6__employees.sql` | `employees` |
| V7 | `V7__attendance.sql` | `work_schedules`, `holidays`, `attendance_records` |
| V8 | `V8__leave.sql` | `leave_types` (+ seed cho công ty hiện có), `leave_requests` |
| V9 | `V9__payroll.sql` | `payroll_policies`, `employee_compensations`, `payroll_runs`, `payroll_lines` |
| V10 | `V10__kpi.sql` | `kpi_goals`, `kpi_check_ins` |
| V11 | `V11__projects.sql` | `projects`, `project_members`, `project_milestones` |
| V12 | `V12__tasks.sql` | `tasks`, `task_assignments`, `task_checklist_items`, `task_comments`, `task_dependencies`, `task_activities` |
| V13 | `V13__hr_projects_permissions.sql` | 45 quyền Phase 2 + gán cho vai trò hệ thống của công ty hiện có |
| V14 | `V14__commerce.sql` | `stores`, `shopify_connections`, `shopify_oauth_states`, `shopify_webhook_events`, `sync_jobs`, `products`, `product_variants`, `store_product_listings`, `store_variant_listings`, `customers`, `customer_store_links`, `orders`, `order_items` |
| V15 | `V15__commerce_permissions.sql` | 19 quyền Phase 3 (store, product, customer, order) + gán vai trò hệ thống |
| V16 | `V16__product_description_text.sql` | `products.description` → `text` (mô tả HTML Shopify vượt 10 000 ký tự) |
| V17 | `V17__inventory_procurement.sql` | `document_sequences`, `product_categories`, `product_brands` (+ `products.category_id/brand_id`, `product_variants.unit`), `warehouses`, `inventory_balances`, `stock_documents`, `stock_document_lines`, `stock_movements` (+ trigger chặn UPDATE), `stock_reservations`, `fulfillments`, `fulfillment_lines`, `suppliers`, `supplier_products`, `purchase_requests`, `purchase_request_lines`, `purchase_orders`, `purchase_order_lines`, `purchase_receipts`, `purchase_payments`, `supplier_reviews` |
| V18 | `V18__inventory_procurement_permissions.sql` | 25 quyền Phase 4 + gán vai trò hệ thống, vai trò mới PURCHASER cho công ty hiện có |
| V20 | `V20__operations_workflow.sql` | `wf_team_members`, `wf_products`, `wf_c2_items`, `wf_questions`, `wf_tasks`, `wf_qc_logs` (trigger chặn UPDATE); CHECK giữ các quy tắc tự QC / tự duyệt, lý do kẹt, link kết quả, kết quả QC theo số lỗi; 3 quyền `workflow:*`, vai trò OPERATIONS_MANAGER, OPERATIONS_STAFF |
| V21 | `V21__workflow_coordination.sql` | `wf_handoffs`, `wf_issues`, `wf_c3_items`; `wf_products` thêm người gửi / duyệt C3 và quyết định ra mắt (thay `c3_evidence`); CHECK: cờ đăng web / chạy Ads theo quyết định; không thêm quyền |
| V22 | `V22__notifications.sql` | `notifications`: loại + tham số (nội dung do giao diện dựng), đối tượng liên quan, khóa chống trùng theo người, `seq` để sắp xếp; không thêm quyền |
| V23 | `V23__workflow_changes.sql` | `wf_changes` (người duyệt khác người đề xuất), `wf_change_parties` (mỗi phòng một dòng, nối tới việc cập nhật); không thêm quyền |
| V24 | `V24__workflow_import.sql` | `wf_tasks.external_ref`, `wf_questions.external_ref`: mã trong Excel, duy nhất theo công ty / sản phẩm để không nhập trùng |
| V25 | `V25__workflow_metrics.sql` | `wf_task_events` (lịch sử trạng thái việc, chỉ thêm), `wf_metrics` (mục tiêu và trạng thái khác bản gốc), `wf_metric_logs` (số nhập tay theo người × tuần); không thêm quyền |
| V26 | `V26__sla_alerts.sql` | `wf_sla_alerts`: lần quá hạn SLA nào đã báo (việc + SLA + lúc bắt đầu tính); không thêm quyền |
| V27 | `V27__work_days_length.sql` | `work_schedules.work_days` dài 60 ký tự: trước đó lịch từ 5 ngày trở lên không lưu được |
| V19 | `V19__order_fulfillment.sql` | `orders.note/shipping_name/shipping_phone/shipping_address (jsonb)/shipping_method`, `order_items.custom_attributes (jsonb)`, `stores.handling_days`, bảng `order_work`, `fulfillments` (kho / chứng từ có thể null, `tracking_url`, `notify_customer`, `shopify_status`, `shopify_fulfillment_id`, `request_id` unique/công ty), `sync_jobs.reference_id` + loại FULFILL, 3 quyền `fulfillment:*`, vai trò FULFILLMENT_STAFF |

## Bảng

### identity
- **users** — `email` (unique, lowercase), `full_name`, `password_hash` (BCrypt), `status` ACTIVE/DISABLED, `super_admin`, `must_change_password`, `mfa_enabled`, `mfa_secret_enc` / `mfa_pending_secret_enc` (AES-256-GCM, `v1:` prefix), `mfa_last_used_step` (chống replay TOTP), `failed_login_attempts`, `locked_until`, `last_login_at`, `password_changed_at`, `locale`. CHECK: bật MFA ⇒ có secret.
- **user_recovery_codes** — `user_id` FK cascade, `code_hash` (SHA-256), `used_at`. Index một phần trên mã chưa dùng.

### company
- **companies** — `code` (unique, không phân biệt hoa thường), `name`, `legal_name`, `tax_code`, liên hệ, `base_currency` (ISO 4217), `timezone` (IANA), `default_locale`, `fiscal_year_start_month` (1–12), `require_mfa`, `status` ACTIVE/SUSPENDED/ARCHIVED, `created_by`.
- **branches** — `company_id`, `code` (unique trong công ty), `name`, địa chỉ, `status` ACTIVE/INACTIVE. Index `(company_id, status)`.

### access
- **permissions** — `code` PK = `resource:action` (CHECK), `module`, `resource`, `action` ∈ {read,create,update,delete,approve,export,manage}.
- **roles** — theo công ty, `code` unique trong công ty, `system_role`.
- **role_permissions** — (role_id, permission_code) FK tới catalog.
- **company_memberships** — (company_id, user_id) unique, `status` ACTIVE/SUSPENDED, `job_title`, `joined_at`. Một người dùng thuộc nhiều công ty.
- **role_assignments** — membership × role × `scope_type` (COMPANY/BRANCH/DEPARTMENT/STORE/WAREHOUSE/PROJECT) × `scope_id`. CHECK: COMPANY ⇔ `scope_id IS NULL`. Unique index có xử lý NULL. `role_id ON DELETE RESTRICT`. **Trigger `trg_role_assignment_tenant`** từ chối vai trò không cùng công ty với membership.

### audit
- **audit_logs** — `company_id` (null cho sự kiện đăng nhập/nền tảng), `actor_user_id`, `actor_email`, `action`, `resource_type`, `resource_id`, `summary`, `details jsonb`, `ip_address`, `user_agent`, `created_at`. Không FK (log tồn tại sau khi đối tượng bị xóa). Index `(company_id, created_at desc)`, `(actor_user_id, created_at desc)`, `(company_id, action)`. **Trigger append-only** chặn UPDATE/DELETE.

### Phase 2 — mẫu cô lập tenant ở mức DB
Từ V5, mọi bảng theo công ty có `UNIQUE (company_id, id)` và bảng con tham chiếu bằng **khóa ngoại kép** `(company_id, <x>_id)` → DB tự từ chối liên kết chéo công ty (vd nhân viên công ty A vào phòng ban công ty B). Cột tham chiếu tùy chọn dùng `ON DELETE SET NULL (<cột>)` (PostgreSQL 15+) để không xóa nhầm `company_id`.

### organization (V5)
- **departments** — cây phòng ban: `parent_id` (FK kép, RESTRICT; ứng dụng chặn vòng lặp), `branch_id`, `code` unique/công ty, `manager_user_id` → users, `status`.
- **positions** — chức danh: `code` unique/công ty, `level` 1–20, `department_id` tùy chọn.

### employees (V6)
- **employees** — tách khỏi tài khoản đăng nhập; `user_id` tùy chọn (unique/công ty) cho tự phục vụ. Thông tin công việc (mã, phòng ban, chức danh, quản lý trực tiếp `manager_id` tự tham chiếu, loại hợp đồng, trạng thái PROBATION/ACTIVE/ON_LEAVE/TERMINATED, ngày vào/nghỉ). Thông tin nhạy cảm: ngày sinh, liên hệ cá nhân, địa chỉ, `national_id_enc`, `bank_account_enc` (**AES-256-GCM**), người liên hệ khẩn cấp. CHECK: TERMINATED ⇒ có ngày nghỉ việc; ngày nghỉ ≥ ngày vào. **Không có lương** ở bảng này.

### attendance (V7)
- **work_schedules** — 1 dòng/công ty: giờ bắt đầu/kết thúc, phút cho phép muộn, ngày làm việc (mặc định T2–T6, 08:30–17:30, 10 phút; dùng mặc định nếu chưa cấu hình).
- **holidays** — ngày lễ (unique công ty + ngày), loại khỏi ngày công.
- **attendance_records** — unique (công ty, nhân viên, ngày); `check_in_at/check_out_at` (timestamptz), `status` PRESENT/LATE/ABSENT, `source` SELF/MANUAL, `worked_minutes`, `note` (bắt buộc với MANUAL ở ứng dụng).

### leave (V8)
- **leave_types** — `paid`, `annual_quota` (null = không giới hạn). Seed cho mọi công ty: ANNUAL (12 ngày, có lương), SICK (BHXH chi trả, không lương công ty), UNPAID.
- **leave_requests** — `start_date/end_date`, `half_day` (CHECK chỉ 1 ngày), `days numeric(5,1)` tính theo lịch làm việc + ngày lễ, `status` PENDING/APPROVED/REJECTED/CANCELLED, người/thời điểm/ghi chú quyết định. Kiểm tra định mức được tuần tự hóa bằng `pg_advisory_xact_lock` theo nhân viên.

### payroll (V9) — quyền `payroll:*` riêng
- **payroll_policies** — tỷ lệ BH người lao động (mặc định 10,5%), trần lương đóng BH, giảm trừ bản thân/người phụ thuộc (mặc định 15,5 tr / 6,2 tr), biểu thuế lũy tiến `jsonb` (mặc định 7 bậc). *Giá trị khởi tạo — kế toán phải đối chiếu quy định hiện hành.*
- **employee_compensations** — 1 dòng/nhân viên: lương cơ bản, phụ cấp chịu thuế/không chịu thuế, lương đóng BH, số người phụ thuộc.
- **payroll_runs** — unique (công ty, kỳ); DRAFT → SUBMITTED → APPROVED → PAID (SUBMITTED → DRAFT khi trả lại); tổng tiền, người gửi/duyệt.
- **payroll_lines** — phiếu lương từng nhân viên, snapshot mã/tên, công chuẩn/ngày công, mọi khoản tiền `numeric(19,2)`, unique (kỳ, nhân viên).

### kpi (V10)
- **kpi_goals** — nhân viên × kỳ (`YYYY`, `YYYY-MM`, `YYYY-Qn`, CHECK regex), chỉ tiêu > 0, thực hiện, trọng số (0,100], hướng HIGHER/LOWER_IS_BETTER, trạng thái.
- **kpi_check_ins** — lịch sử cập nhật tiến độ (append-only ở ứng dụng).

### projects (V11) & tasks (V12)
- **projects** — `code` (A–Z0–9, tiền tố mã công việc), trạng thái, ưu tiên, ngày, phòng ban, `owner_user_id`, `task_seq` (cấp số công việc, khóa dòng), bộ đếm `task_total/task_done`.
- **project_members** — vai trò trong dự án MANAGER/MEMBER/VIEWER, unique (dự án, user).
- **project_milestones** — mốc, hạn, OPEN/DONE.
- **tasks** — `number` unique/dự án (mã `WEB-12`), `parent_id` (1 cấp công việc con), trạng thái TODO/IN_PROGRESS/IN_REVIEW/DONE/CANCELLED, ưu tiên, ngày, ước lượng giờ, `position` (thứ tự Kanban). Index bảng Kanban `(project_id, status, position)`.
- **task_assignments** (nhiều người thực hiện), **task_checklist_items**, **task_comments**, **task_dependencies** (CHECK không tự phụ thuộc; ứng dụng chặn vòng), **task_activities** (`details jsonb`, lịch sử).
- FK `tasks → projects` RESTRICT: không xóa dự án đã có công việc.

### Quyền (V13)
45 quyền mới (department, position, employee, employee_private, attendance, leave, payroll, kpi, project) và gán cho vai trò hệ thống của **các công ty đã tồn tại** (OWNER nhận toàn bộ), trùng với `RoleTemplates` cho công ty mới.

### commerce (V14) — Shopify là nguồn gốc của dữ liệu cửa hàng, ERP sở hữu danh mục/CRM
- **stores** — `code` unique/công ty, `shop_domain` (CHECK `*.myshopify.com`, **unique toàn hệ thống** khi đang kết nối), `connection_status`, `sync_enabled`, `sync_interval_minutes` (5–1440), `last_synced_at`, `last_error`.
- **shopify_connections** — 1/cửa hàng: `access_token_enc`, `refresh_token_enc` (AES-256-GCM), hạn của từng token, scopes, api_version, con trỏ đồng bộ `products/customers/orders_synced_at`. Giữ lại sau khi gỡ (token bị xóa) để nhận `shop/redact`.
- **shopify_oauth_states** — `state_hash` (SHA-256, unique), công ty, người dùng, shop, `expires_at`, `used_at` (dùng 1 lần).
- **shopify_webhook_events** — `webhook_id` **unique** (idempotency), topic, shop, `resource_gid`, `payload` (chỉ webhook tuân thủ, xóa sau xử lý), trạng thái.
- **sync_jobs** — loại FULL_SYNC/INCREMENTAL_SYNC/REGISTER_WEBHOOKS/WEBHOOK, trạng thái, `attempts`/`max_attempts`, `run_after`, `locked_until`, `last_error`, `stats jsonb`. Index một phần cho job đến hạn; **unique một phần** (store, type) cho job đồng bộ đang chờ.
- **products** / **product_variants** — danh mục nội bộ; `sku` unique/công ty (khóa ghép đa cửa hàng).
- **store_product_listings** / **store_variant_listings** — niêm yết theo cửa hàng: `external_id` (GID) unique/cửa hàng, tiêu đề, trạng thái, giá `numeric(19,2)`, tồn Shopify, `deleted_at`.
- **customers** — CRM: `email` chữ thường unique/công ty (khóa gộp), nguồn INTERNAL/SHOPIFY, trạng thái ACTIVE/INACTIVE/REDACTED. **customer_store_links** — GID khách theo cửa hàng (unique), số đơn, chi tiêu, `redacted_at`.
- **orders** / **order_items** — `external_id` unique/cửa hàng, khách (SET NULL), email, trạng thái thanh toán/giao hàng, tổng tiền, hoàn tiền, thời điểm; dòng hàng liên kết biến thể nội bộ (SET NULL).

### inventory & procurement (V17) — ERP là nguồn gốc
- **document_sequences** — PK (công ty, loại, năm), `next_value` tăng nguyên tử (`INSERT … ON CONFLICT DO UPDATE … RETURNING`).
- **product_categories** (cây, `parent_id` composite FK, CHECK không tự trỏ, tên unique/công ty không phân biệt hoa thường), **product_brands** (tên unique/công ty); `products.category_id/brand_id` SET NULL; `product_variants.unit`.
- **warehouses** — `code` unique/công ty, chi nhánh (SET NULL), trạng thái, `allow_negative`.
- **inventory_balances** — unique (kho, biến thể); `on_hand`, `reserved` (≥ 0), `avg_cost numeric(19,4)` (≥ 0), `reorder_point`. Chỉ ghi dưới khóa dòng.
- **stock_documents** — số unique/công ty, `request_id` unique/công ty (idempotency), loại RECEIPT/ISSUE/TRANSFER/ADJUSTMENT/COUNT, trạng thái DRAFT/POSTED/CANCELLED, CHECK: chỉ TRANSFER có kho đích và kho đích ≠ kho nguồn; tham chiếu PURCHASE_ORDER/FULFILLMENT. **stock_document_lines** — unique (chứng từ, biến thể), `expected_quantity` cho kiểm kê.
- **stock_movements** — bút toán có dấu (≠ 0), `unit_cost`, `on_hand_after`, `avg_cost_after`, `idempotency_key` **unique/công ty**; trigger `stock_movements_immutable` chặn UPDATE (append-only).
- **stock_reservations** — dòng đơn hàng (CASCADE theo đơn), số lượng > 0, ACTIVE/RELEASED/CONSUMED, **unique một phần**: tối đa 1 giữ hàng ACTIVE / dòng đơn. **fulfillments** (số unique, chứng từ kho, mã vận đơn) / **fulfillment_lines**.
- **suppliers** — `code` unique/công ty, MST, liên hệ, `payment_terms_days` (0–365), tiền tệ, trạng thái. **supplier_products** — unique (NCC, biến thể), đơn giá `numeric(19,4)` + tiền tệ, thời gian giao, SL tối thiểu. **supplier_reviews** — điểm 1–5, **unique một phần** 1 đánh giá / đơn mua.
- **purchase_requests** — số unique, người đề nghị, phòng ban (SET NULL), kho nhận, trạng thái DRAFT→SUBMITTED→APPROVED/REJECTED→ORDERED, CANCELLED; người duyệt, thời điểm, ý kiến; liên kết đơn mua. **purchase_request_lines**.
- **purchase_orders** — số unique, NCC, kho, tiền tệ, trạng thái + trạng thái thanh toán, `total`/`paid_amount numeric(19,2)` với CHECK `0 ≤ paid ≤ total`; **unique một phần**: 1 đơn mua chưa hủy / đề nghị. **purchase_order_lines** — unique (đơn, biến thể), CHECK `received ≤ quantity`, `line_total` làm tròn 2 chữ số. **purchase_receipts** — chứng từ kho, tỷ giá `numeric(19,8)`, `request_id` unique/công ty. **purchase_payments** — số tiền > 0, ngày, hình thức.

### order fulfillment (V19)
- **order_work** — 1 dòng / đơn (unique `order_id`, CASCADE theo đơn): công đoạn NEW / IN_PRODUCTION / READY_TO_SHIP / SHIPPED / ON_HOLD / CANCELLED, người phụ trách (SET NULL), `due_at`, cờ CANCELLED_AFTER_START / CHANGED_AFTER_START, ghi chú nội bộ, `items_signature` (SHA-256 của dòng hàng + số lượng + cá nhân hóa để phát hiện đơn bị sửa). Migration tạo sẵn cho đơn hiện có (hủy → CANCELLED, FULFILLED → SHIPPED, còn lại NEW).
- Địa chỉ giao, tên, SĐT, ghi chú và `custom_attributes` là dữ liệu cá nhân: bị xóa khi `customers/redact` / `shop/redact`.

## Dữ liệu bootstrap
- 21 quyền Phase 1 (V3) + 45 quyền Phase 2 (V13) + 19 quyền Phase 3 (V15) + 25 quyền Phase 4 (V18) + 3 quyền xử lý đơn (V19) + 3 quyền vận hành (V20) = 116.
- Super Admin đầu tiên tạo lúc khởi động từ `ERP_BOOTSTRAP_ADMIN_EMAIL/PASSWORD` nếu chưa có Super Admin (không có mật khẩu trong migration), buộc đổi mật khẩu.
- Khi tạo công ty: 16 vai trò hệ thống (thêm PURCHASER, FULFILLMENT_STAFF, OPERATIONS_MANAGER, OPERATIONS_STAFF) + membership Owner (cùng transaction).

## Kiểm thử migration
`MigrationIT` (Testcontainers PostgreSQL 18 sạch): tất cả migration V1–V27 SUCCESS, không pending, catalog 116 quyền, audit append-only, trigger cô lập tenant, CHECK email lowercase. Hibernate `validate` khớp schema khi context khởi động.

## Sao lưu
`infrastructure/backup/backup.ps1` (`pg_dump -Fc`) và `restore.ps1`. Luôn sao lưu `ERP_ENCRYPTION_KEY` cùng bản dump.
