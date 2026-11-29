# Tiến độ — Company ERP Pro

## Phase 1 — Foundation ✅ (2026-11-29)

### Chức năng đã hoàn thành (có DB, API, UI, phân quyền và test)
- **Nền tảng:** Spring Boot 4.1.3 + Spring Modulith (5 module + shared, đã verify), Flyway (4 migration), xử lý lỗi toàn cục RFC 9457, quy ước phân trang/sort allowlist, health/readiness, Prometheus metrics, OpenAPI.
- **Xác thực:** đăng nhập session (Redis), CSRF, đăng xuất, khóa tài khoản sau 5 lần sai, rate limit (Redis), bắt buộc đổi mật khẩu khởi tạo, đổi mật khẩu (thu hồi phiên khác), hồ sơ cá nhân/ngôn ngữ.
- **MFA TOTP:** đăng ký bằng QR, xác minh, 10 mã khôi phục dùng 1 lần, tạo lại mã, tắt MFA (cần mật khẩu + mã), chống replay; công ty có thể **bắt buộc MFA**.
- **Công ty:** tạo công ty (Super Admin), hồ sơ & cấu hình (tiền tệ, múi giờ, ngôn ngữ, năm tài chính, chính sách MFA) có optimistic locking; **Chi nhánh** CRUD + tìm kiếm/lọc/sort/phân trang.
- **Người dùng & RBAC:** thành viên đa công ty, thêm user mới/có sẵn, tạm khóa/kích hoạt (đơn lẻ & hàng loạt), xóa khỏi công ty, 12 vai trò hệ thống/công ty + vai trò tùy chỉnh, ma trận quyền, gán vai trò theo phạm vi Công ty/Chi nhánh, chống leo thang đặc quyền, bảo vệ Owner cuối cùng, quản trị tài khoản nền tảng (Super Admin: vô hiệu hóa/mở khóa).
- **Cô lập tenant:** kiểm tra membership mỗi request, 404 cho ID của công ty khác, trigger DB.
- **Audit log:** append-only, lọc theo hành động/thời gian, xuất CSV.
- **Giao diện:** layout SaaS (sidebar 13 nhóm, topbar, company switcher, Ctrl+K global search, breadcrumbs, theme sáng/tối/hệ thống, vi/en), dashboard từ số liệu thật, các trang Hồ sơ công ty, Chi nhánh, Người dùng & thành viên, Vai trò & phân quyền, Nhật ký, Tài khoản & bảo mật, Quản lý công ty, Tài khoản hệ thống.
- **Hạ tầng:** Docker Compose (Postgres 18, Redis 8, MinIO, API, Web, Caddy HTTPS, Prometheus), Dockerfile đa tầng non-root, script `.env`, dev, backup/restore, GitHub Actions CI.

### File chính đã tạo
- Backend: `pom.xml`, `src/main/java/com/company/erp/**` (shared, modules/identity|company|access|audit|analytics), `db/migration/V1..V4`, `application.yml`, `Dockerfile`; tests `src/test/**`.
- Frontend (repo erp-frontend): `src/{app,features,components,providers,lib,hooks,types,test}/**`, `next.config.ts`, `vitest.config.mts`, `playwright.config.ts`, `e2e/phase1.spec.ts`, `Dockerfile`.
- Hạ tầng/docs: `docker-compose.yml`, `.env.example`, `scripts/*.ps1`, `infrastructure/**`, `.github/workflows/ci.yml`, `README.md`, `docs/*.md`.

### Endpoint hoạt động
Xem [API.md](API.md) — auth (5), account (8), admin users (3), companies (3), branches (5), access (14), audit (2), dashboard (1).

### Test
Backend 67/67, frontend 20/20, E2E 3/3 — chi tiết và giới hạn tại [TEST_REPORT.md](TEST_REPORT.md).

### Còn thiếu / chưa làm trong Phase 1 (có chủ đích hoặc để phase sau)
- **Thông báo (chuông), lịch công ty, thông báo nội bộ, sơ đồ tổ chức, quản lý chức danh** — chưa làm (Organization ở Phase 2, Notifications ở Phase 6). Topbar không hiển thị chuông giả.
- **Phòng ban** chưa có (Phase 2) → phạm vi DEPARTMENT/STORE/WAREHOUSE/PROJECT có trong schema nhưng API trả `SCOPE_TYPE_NOT_SUPPORTED`.
- **Email:** chưa có dịch vụ gửi mail → không có "quên mật khẩu"/mời qua email; admin đặt mật khẩu khởi tạo, người dùng buộc đổi. Super Admin chưa có chức năng reset MFA cho người dùng mất thiết bị (chỉ có recovery code).
- **Danh sách & thu hồi phiên đang hoạt động** trên UI, lịch sử đăng nhập cá nhân — chưa có màn hình (dữ liệu đã ghi trong audit).
- Bản dịch tiếng Anh mới phủ phần khung/auth/dashboard; phần còn lại fallback tiếng Việt.
- Spring Batch, MinIO bucket/policy, xoay khóa mã hóa (key rotation) — chưa dùng ở Phase 1.
- CI workflow đã viết nhưng **chưa chạy trên GitHub** (repo chưa có remote). Docker image build: xem TEST_REPORT.
- Load test, security review độc lập, tối ưu hiệu năng → Phase 7.

## Phase 2 — HRM & Projects ✅ (2026-11-29)

### Chức năng đã hoàn thành (DB, API, UI, phân quyền, test)
- **Tổ chức:** phòng ban dạng cây (chống vòng lặp, người quản lý, chi nhánh), sơ đồ tổ chức có số nhân sự, chức danh. Phân quyền **theo phòng ban** (gồm phòng ban con) và **theo dự án** đã kích hoạt trong màn hình gán vai trò.
- **Nhân viên:** hồ sơ tách khỏi tài khoản (liên kết tùy chọn), quản lý trực tiếp (chống vòng), trạng thái/loại hợp đồng, thông tin cá nhân nhạy cảm với quyền riêng `employee_private:*` (CCCD, số tài khoản mã hóa AES-256-GCM, không vào audit), xuất CSV, Cổng nhân viên (tự xem hồ sơ, tự sửa liên hệ).
- **Chấm công:** tự chấm công vào/ra (giờ server, múi giờ công ty, đi muộn theo lịch + phút cho phép), chấm công thủ công bắt buộc lý do (audit), bảng tổng hợp theo kỳ, lịch làm việc, ngày lễ.
- **Nghỉ phép:** loại nghỉ (có lương/không lương, định mức năm; seed 3 loại), đơn nghỉ (nửa ngày, tính theo ngày làm việc trừ ngày lễ), kiểm tra trùng và định mức (khóa tư vấn theo nhân viên), hàng chờ duyệt theo phòng ban, duyệt/từ chối (bắt buộc lý do)/hủy/thu hồi, không tự duyệt, số ngày phép còn lại.
- **Lương:** lương nhân viên, chính sách BH/thuế TNCN lũy tiến cấu hình được, kỳ lương tính tự động từ công chuẩn + nghỉ phép/chấm công (tỷ lệ theo ngày vào/nghỉ việc), điều chỉnh thưởng/khấu trừ/ngày công, gửi duyệt → duyệt (tách biệt người gửi/người duyệt) → đã chi, trả lại có lý do, xuất CSV, phiếu lương tự phục vụ. BigDecimal, quyền `payroll:*` tách khỏi HR, không ghi số tiền vào audit.
- **KPI:** giao mục tiêu theo nhân viên × kỳ, trọng số, hướng (cao/thấp tốt hơn), nhân viên tự cập nhật tiến độ (có lịch sử), điểm có trọng số (trần 150%), bảng điểm.
- **Dự án & công việc:** dự án, thành viên với vai trò dự án, mốc; công việc (mã `WEB-12`), công việc con, nhiều người thực hiện, checklist, phụ thuộc (chống vòng, chặn hoàn thành), bình luận, lịch sử hoạt động; **luật chuyển trạng thái theo vai trò**; **Kanban kéo thả** + danh sách + "Việc của tôi"; dự án đã đóng chỉ đọc.
- **Dashboard:** việc của tôi/quá hạn, dự án đang chạy, nhân sự, đơn nghỉ chờ duyệt, đã chấm công hôm nay, kỳ lương chờ duyệt (theo quyền).

### File chính
- Backend: `modules/{organization,employees,attendance,leave,payroll,kpi,projects,tasks}/**`, `shared/security/ScopeTargetValidator`, `ScopedResourceDeletedEvent`, `shared/export/Csv`, `access/MemberDirectory`, migrations `V5`–`V13`; tests `OrganizationEmployeesIT`, `HrWorkflowIT`, `ProjectsTasksIT`, `PayrollCalculatorTest`, `HrDomainTest`, `support/CompanyTest`.
- Frontend: `features/{org,employees,attendance,leave,payroll,kpi,projects,portal,hr}/**`, trang `app/(app)/{org,hr,work}/**`, `types/hr.ts`, `lib/i18n/vi-hr.ts`, `e2e/phase2.spec.ts`.

### Endpoint
Xem [API.md](API.md) mục Phase 2.

### Còn thiếu / để phase sau
- **Đính kèm tệp** cho công việc/hồ sơ nhân viên — cần lưu trữ S3 (Phase 6, image MinIO chưa pull được).
- Trong danh sách HRM của master prompt nhưng ngoài phạm vi Phase 2: hợp đồng, tài liệu nhân viên, tuyển dụng/ứng viên, onboarding/offboarding, ca làm việc, tăng ca, phúc lợi, đào tạo. Dự án: lịch, Gantt, sprint, timesheet, workload, báo cáo dự án.
- **Approval Center** tập trung (Phase 5): hiện phê duyệt nằm trong từng module (nghỉ phép, kỳ lương).
- Thông báo (email/chuông) khi giao việc, duyệt đơn — Phase 6.
- Giá trị mặc định thuế TNCN/BH chỉ là khởi tạo, **cần kế toán xác nhận** theo quy định hiện hành.
- Bản dịch tiếng Anh cho Phase 2 chưa có (fallback tiếng Việt).
- CI GitHub Actions vẫn chưa chạy (chưa có remote).

### Bước tiếp theo — Phase 3 (Shopify & Commerce)
