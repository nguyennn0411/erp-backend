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
- CI GitHub Actions: repo đã có remote GitHub nhưng kết quả chạy chưa được kiểm tra.

## Phase 3 — Shopify & Commerce ✅ (2026-11-29; kết nối Shopify thật xác minh 2026-12-01)

### Chức năng đã hoàn thành
- **Cửa hàng (stores):** nhiều cửa hàng/công ty, mã/tên, trạng thái kết nối, cấu hình tự đồng bộ + chu kỳ; phân quyền **theo cửa hàng** (phạm vi STORE, vd Trưởng kinh doanh của 1 shop chỉ thấy shop đó và đơn của nó).
- **Shopify OAuth (authorization code grant):** state ngẫu nhiên 256-bit, lưu hash, dùng 1 lần, hết hạn 10 phút, gắn với người bắt đầu; kiểm tra HMAC callback (hex), tên miền shop (regex neo 2 đầu + khớp state), timestamp (chống replay); đổi code lấy **offline token có hạn** (`expiring=1`) + refresh token; một shop chỉ kết nối vào một cửa hàng.
- **Token:** mã hóa AES-256-GCM khi lưu, không bao giờ trả ra API/log; tự refresh trước hạn 60 giây dưới khóa dòng (không xoay song song), **lưu cặp token mới (rotation)** trước khi dùng; refresh hết hạn → cửa hàng ERROR, cần kết nối lại.
- **GraphQL Admin API 2026-10:** sản phẩm + biến thể, khách hàng, đơn hàng + dòng hàng; phân trang cursor; tránh field deprecated; **throttle** theo bucket chi phí (chờ theo restoreRate), 429/5xx retry với backoff.
- **Đồng bộ:** toàn bộ (khi kết nối / thủ công) và gia tăng (theo lịch, `updated_at:>` có cửa sổ chồng lấn; khách hàng chồng 1 ngày vì bộ lọc theo ngày), thủ công từ UI, lịch sử job, chạy lại job lỗi.
- **Job nền:** hàng đợi trong PostgreSQL (`sync_jobs`), claim bằng `FOR UPDATE SKIP LOCKED` (chạy được nhiều instance), enqueue idempotent (1 job chờ/loại/cửa hàng), retry backoff 30s→30 phút tối đa 5 lần, khôi phục job của worker chết; bộ lập lịch gia tăng.
- **Webhook:** HMAC base64 trên **raw body**, 401 khi sai; **idempotent theo X-Shopify-Webhook-Id** (unique), trả 200 nhanh rồi xử lý bất đồng bộ bằng cách đọc lại tài nguyên qua GraphQL (không phụ thuộc thứ tự payload); đơn cũ hơn bản đã lưu bị bỏ qua; đăng ký webhook qua `webhookSubscriptionCreate` (`uri`) khi có URL public.
- **Gỡ cài đặt & thu hồi:** `app/uninstalled` và nút "Ngắt kết nối" (gọi thu hồi quyền ở Shopify, best effort) → xóa token, hủy job chờ, cửa hàng DISCONNECTED; dữ liệu đã đồng bộ được giữ.
- **Tuân thủ quyền riêng tư:** `customers/redact` (xóa dữ liệu cá nhân khách + email trên đơn), `shop/redact` (xóa dữ liệu cá nhân của shop, xóa kết nối), `customers/data_request` (ghi nhận + audit, không ghi PII); payload chỉ giữ tới khi xử lý.
- **Sản phẩm:** danh mục nội bộ + niêm yết theo cửa hàng (tiêu đề, trạng thái, giá, tồn theo Shopify); **ghép theo SKU** giữa các cửa hàng (không tạo trùng); sửa tên/trạng thái nội bộ.
- **Khách hàng (CRM):** khách nội bộ (CRUD, xuất CSV) + khách đồng bộ, **gộp trùng theo email**, liên kết từng cửa hàng với số đơn/chi tiêu Shopify; đồng bộ không ghi đè dữ liệu ERP.
- **Đơn hàng:** chỉ đọc (Shopify là nguồn gốc), lọc theo cửa hàng/khách/trạng thái thanh toán, chi tiết dòng hàng liên kết biến thể nội bộ, xuất CSV.
- **Phân tích:** bảng điều khiển đồng bộ (trạng thái, job 24h, lỗi gần đây, đơn/doanh thu/AOV/tỷ lệ hoàn 30 ngày theo cửa hàng), dashboard có khối bán hàng 30 ngày.

### Nguồn dữ liệu gốc (source of truth)
| Dữ liệu | Nguồn gốc | ERP |
|---|---|---|
| Niêm yết sản phẩm theo cửa hàng (tiêu đề, trạng thái, giá, tồn Shopify) | Shopify | chỉ đọc |
| Đơn hàng, dòng hàng, trạng thái thanh toán/giao hàng, hoàn tiền | Shopify | chỉ đọc |
| Hồ sơ khách trên Shopify, số đơn/chi tiêu theo cửa hàng | Shopify | chỉ đọc (bổ sung chỗ trống cho CRM) |
| Danh mục sản phẩm nội bộ (tên, trạng thái), liên kết SKU | ERP | sở hữu |
| Hồ sơ khách CRM (tên, email, điện thoại, ghi chú), khách nội bộ | ERP | sở hữu |
| Cấu hình cửa hàng, token, lịch đồng bộ, lịch sử job/webhook | ERP | sở hữu |

### Kết nối thật / còn thiếu
- **Đã xác minh 2026-12-01 — kết nối Shopify thật (luồng #8):** app "Company ERP" (Dev Dashboard, không nhúng, scope `read_products,read_orders,read_customers`) cài lên shop thật qua OAuth trên trình duyệt; URL public tạm bằng Cloudflare quick tunnel. 8 webhook đăng ký thành công; đồng bộ toàn bộ: 50 sản phẩm / 1 284 biến thể, 3 khách hàng, 1 đơn hàng (các truy vấn GraphQL 2026-10 chạy đúng trên store thật). Lỗi phát hiện và đã sửa: mô tả HTML sản phẩm > 10 000 ký tự (V16 đổi `products.description` sang `text`); thông báo lỗi job không còn chứa câu SQL kèm dữ liệu.
- Còn lại: URL quick tunnel đổi mỗi lần khởi động — production cần tên miền cố định (Caddy) và cập nhật URL trong app Shopify; chưa kiểm thử webhook do Shopify thật gửi tới.
- Webhook tuân thủ (`customers/data_request`, `customers/redact`, `shop/redact`) phải khai báo trong cấu hình app (`shopify.app.toml`, `compliance_topics`), không qua API — cần làm khi tạo app.
- Đơn hàng cũ hơn 60 ngày cần scope được phê duyệt `read_all_orders`.
- Hoàn tiền chi tiết (refund lines) chưa đồng bộ — chỉ lưu tổng hoàn tiền và trạng thái. Giao hàng trong ERP: xem Phase 4.
- Bulk operations cho shop rất lớn chưa dùng.
- Bản dịch tiếng Anh cho Phase 3 chưa có (fallback tiếng Việt).

## Phase 4 — Inventory & Procurement ✅ (2026-12-01)

### Chức năng đã hoàn thành (DB, API, UI, phân quyền, test)
- **Danh mục sản phẩm nội bộ (PIM / SKU):** tạo sản phẩm nội bộ nhiều biến thể; sửa / thêm biến thể (SKU, tên, mã vạch, đơn vị); **SKU duy nhất trong công ty, không phân biệt hoa thường** (kiểm tra ở service + unique index); danh mục dạng cây (chặn vòng lặp) và thương hiệu, lọc theo danh mục/thương hiệu; bộ chọn sản phẩm tìm theo SKU / tên / mã vạch. Sản phẩm Shopify vẫn ghép theo SKU; danh mục, thương hiệu, SKU, đơn vị do ERP quản lý.
- **Kho hàng:** nhiều kho/công ty, gắn chi nhánh, trạng thái, **chính sách tồn âm theo kho** (mặc định cấm); phân quyền **theo kho** (phạm vi WAREHOUSE: thủ kho chỉ thấy và thao tác kho được giao); không xóa kho đã phát sinh.
- **Tồn kho & sổ kho:** tồn theo (kho, biến thể): tồn thực, đang giữ, khả dụng, **giá vốn bình quân gia quyền di động** (tiền tệ gốc công ty, 4 chữ số, HALF_UP), mức tồn tối thiểu + **cảnh báo tồn thấp**, giá trị tồn theo kho; **sổ kho chỉ ghi thêm** (trigger DB chặn UPDATE) với tồn sau / giá vốn sau mỗi bút toán; đối chiếu số lượng Shopify báo cáo (chỉ đọc); xuất CSV.
- **Chứng từ kho:** nhập kho (có đơn giá vốn), xuất kho (bắt buộc lý do), chuyển kho (mang giá vốn sang kho đích), điều chỉnh (số có dấu, cần quyền `inventory:approve`), **kiểm kê** (mở phiếu chụp tồn sổ sách → nhập số đếm → chốt: tồn thực = số đếm, sinh bút toán điều chỉnh). Mỗi chứng từ ghi sổ trọn vẹn trong 1 transaction.
- **Nhất quán & idempotency:** mọi thay đổi tồn đi qua `StockLedger`: khóa dòng tồn (`SELECT … FOR UPDATE` + refresh), kiểm tra chính sách (không xuất vượt tồn **khả dụng** = tồn thực − đang giữ), ghi bút toán cùng transaction; khóa idempotency duy nhất trên mỗi bút toán (`DOC:…`, `FUL:…`) + `requestId` do client gửi trên chứng từ / nhận hàng / giao hàng → gửi lại không ghi sổ 2 lần. Test song song: 2 lệnh xuất 6/10 đồng thời → đúng 1 thành công.
- **Giữ hàng & giao hàng (Fulfillment):** trên đơn Shopify: giữ hàng ở một kho (giảm khả dụng), giao một phần / toàn bộ (bút toán SALE, tiêu thụ hàng giữ), không giao vượt số còn lại, mã vận đơn; **đơn bị hủy trên Shopify → tự nhả hàng giữ** (sự kiện `OrderCancelledEvent`). Trạng thái giao hàng trên Shopify không bị thay đổi.
- **Nhà cung cấp:** hồ sơ (mã, MST, liên hệ, hạn thanh toán, tiền tệ, trạng thái), **bảng giá theo sản phẩm** (mã hàng NCC, đơn giá, thời gian giao, SL tối thiểu — Supplier Mapping), **đánh giá** chất lượng / giao hàng (1 lần / đơn mua đã nhận), điểm trung bình.
- **Quy trình mua hàng:** Đề nghị mua (nháp → gửi duyệt) → **Duyệt / từ chối** (`purchase_request:approve`, **không tự duyệt đề nghị của mình**, từ chối bắt buộc lý do) → **Đơn mua** (từ đề nghị: đơn giá lấy từ bảng giá NCC cùng tiền tệ, nếu không thì giá dự kiến; hoặc tạo trực tiếp) → phát hành (khóa dòng/giá, mọi dòng phải có giá) → **Nhận hàng** (một phần / toàn bộ, chặn nhận vượt, cần thêm `inventory:create` tại kho nhận, idempotent; đơn ngoại tệ bắt buộc tỷ giá → giá vốn nhập kho theo tiền tệ gốc) → **Thanh toán** (`purchase_order:approve`, không vượt công nợ, 2 chữ số) → **Hoàn tất** tự động khi đã nhận đủ và trả đủ. Hủy đơn chưa nhận → đề nghị trở về "Đã duyệt". **Audit từng giai đoạn.**
- **Tổng quan mua hàng:** đề nghị chờ duyệt / chờ đặt, đơn đang mở, **công nợ phải trả theo từng tiền tệ (không cộng gộp)**, NCC chi tiêu nhiều nhất 12 tháng, đơn gần đây; xuất CSV đơn mua.
- **Phân quyền:** 25 quyền mới (warehouse, inventory, supplier, purchase_request, purchase_order), vai trò hệ thống mới **PURCHASER**; cập nhật CEO, Quản lý kho, Trưởng tài chính, Kế toán, Trưởng kinh doanh, Kiểm toán viên. Tách nhiệm vụ: người mua không tự nhập kho, không ghi nhận thanh toán; người đề nghị không tự duyệt.

### Nguồn dữ liệu gốc (bổ sung)
| Dữ liệu | Nguồn gốc |
|---|---|
| Kho, tồn kho, giá vốn, sổ kho, giữ hàng, giao hàng từ kho | ERP |
| Nhà cung cấp, bảng giá NCC, đề nghị / đơn mua, nhận hàng, thanh toán NCC | ERP |
| Số lượng tồn trên Shopify | Shopify (chỉ đọc, hiển thị để đối chiếu) |

### Còn thiếu / để phase sau
- **Đồng bộ tồn kho lên Shopify** (ERP → Shopify) và tạo fulfillment trên Shopify: cần scope ghi (`write_inventory`, `write_fulfillments`) — chưa làm; ERP hiện chỉ đọc số lượng Shopify.
- Báo giá NCC (quotations) và hợp đồng NCC → Phase 5 (Contracts). Duyệt điều chỉnh tồn kho qua Trung tâm phê duyệt tập trung → Phase 5 (hiện dùng quyền `inventory:approve`).
- Thanh toán NCC chỉ là theo dõi, chưa phải bút toán kế toán (Phase 5 Finance). Chưa quản lý lô / hạn dùng / serial, vị trí kệ.
- Bản dịch tiếng Anh cho Phase 4 chưa có (fallback tiếng Việt).

## Bổ sung — Tự fulfill đơn Shopify ✅ (2026-12-02)

Mô hình của cửa hàng: tự sản xuất (thêu tên theo yêu cầu), đóng gói và gửi hàng. Đã thêm:

1. **Thông tin để làm và gửi hàng** (đồng bộ từ Shopify): **nội dung cá nhân hóa** của từng dòng hàng (`customAttributes`, bỏ thuộc tính ẩn bắt đầu bằng `_`), **địa chỉ giao**, tên / SĐT người nhận, phương thức vận chuyển, **ghi chú của khách**. Địa chỉ / tên / SĐT là *dữ liệu khách hàng được bảo vệ*: nếu app chưa được cấp, Shopify trả `null` + lỗi trường → ERP vẫn đồng bộ phần còn lại (không làm hỏng cả lần đồng bộ). `customers/redact`, `shop/redact` xóa cả địa chỉ, ghi chú và nội dung cá nhân hóa.
2. **Bảng xử lý đơn** (`/fulfillment`): mỗi đơn có công đoạn **Mới → Đang sản xuất → Chờ gửi → Đã gửi** (+ Tạm giữ, Đã hủy), người phụ trách, **hạn gửi** = ngày đặt + số ngày xử lý của cửa hàng (mặc định 3, sửa trong cài đặt cửa hàng), lọc trễ hạn / của tôi / chưa giao / cần chú ý, chuyển công đoạn và giao việc hàng loạt, **in phiếu sản xuất và phiếu đóng gói** (mỗi đơn một trang). Khi khách **sửa** hoặc **hủy** đơn trên Shopify sau khi đã bắt đầu làm → đơn được gắn cờ "Cần chú ý" (bấm "Đã xem" để xóa cờ); đơn được fulfill thẳng trong Shopify admin → tự chuyển "Đã gửi". Vai trò mới **Nhân viên xử lý đơn** (FULFILLMENT_STAFF); quyền `fulfillment:read/update/manage`.
3. **Gửi hàng & cập nhật Shopify:** ghi nhận gửi hàng **không trừ kho** (hàng làm theo đơn) hoặc trừ kho (Phase 4), nhập đơn vị vận chuyển, mã vận đơn, link tra cứu, chọn Shopify có email báo khách hay không → job nền FULFILL gọi `fulfillmentCreate` trên fulfillment order của đơn. Chống fulfill trùng: phân bổ theo `remainingQuantity` còn mở trên Shopify; gửi lại cùng `requestId` không tạo lần giao mới. Thiếu quyền (ACCESS_DENIED) → lần giao báo "Cập nhật Shopify lỗi", không retry vô ích; cấp quyền xong bấm "Gửi lại lên Shopify".
4. **Địa chỉ public cố định:** dịch vụ `tunnel` (Cloudflare named tunnel, profile `tunnel`) trong docker-compose, đọc `CLOUDFLARE_TUNNEL_TOKEN` từ `.env`. **BLOCKED — cần tài khoản Cloudflare + tên miền của chủ shop** để tạo tunnel và hostname (vd `erp.<tên-miền>`); sau đó cập nhật `ERP_SHOPIFY_REDIRECT_URI` / `ERP_SHOPIFY_WEBHOOK_BASE_URL` và URL trong app Shopify.

**Việc chủ shop cần làm để chạy thật:** (a) trong Dev Dashboard, app "Company ERP" phải có thêm scope `read_merchant_managed_fulfillment_orders, write_merchant_managed_fulfillment_orders` (phát hành version mới); (b) trong ERP, trang cửa hàng hiện banner "Cấp quyền mới" → bấm và duyệt trên Shopify; (c) có địa chỉ public cố định (bước 4).

## Nhập từ Excel (2026-12-26)

**Vận hành → Nhập từ Excel** (quản lý vận hành): chọn file F01 hoặc F26 (V1.0 và V1.1), xem trước từng dòng, ghép tên trong file với người trong đội, rồi nhập. Xem trước chạy đúng luồng nhập thật rồi hoàn tác; lúc nhập, nếu kết quả khác bản đã xem thì từ chối.

- **F01:** sản phẩm và câu hỏi. SKU trong file được dò trong ERP để liên kết sản phẩm; không có thì để trống, không tự tạo sản phẩm hay SKU. 13 mục C2 vẫn phải xác nhận trong ERP.
- **F26:** việc chưa xong, kèm việc phụ thuộc. Việc đang QC, bị trả lại hoặc đã duyệt trong Excel về **Đang làm** và phải QC, duyệt lại trong ERP. Việc đã xong hoặc đã hủy bị bỏ qua. Trạng thái cũ, link và mã Excel nằm trong ghi chú.
- **Bỏ qua:** dòng SAMPLE, dòng đã có. Dòng lỗi được liệt kê kèm lý do; sửa trong Excel rồi nhập lại. Không sửa dữ liệu đã có.
- **Không nhập:** 03_CLAIMS, 04_FBV, 06_C2_HANDOFF (F01); việc trong 12_ARCHIVE (F26); F27, F28.

## Thay đổi sau bàn giao (2026-12-26)

SYS-05 bước 9, tại **Vận hành → Thay đổi** hoặc trong phiếu sản phẩm. Phòng sở hữu dữ liệu ghi giá trị cũ → mới, ngày áp dụng, phiên bản. Hệ thống tự liệt kê mọi phòng đang dùng (đã nhận bàn giao hoặc có việc trên sản phẩm); phòng nào cũng phải được đánh giá Có / Cần kiểm tra / Không.

- Người khác duyệt thì các phòng mới được báo. Mỗi phòng bị ảnh hưởng nhận một việc `REPAIR`, đi qua QC và duyệt như mọi việc.
- Đổi giá, hoặc thay đổi chạm checkout / quảng cáo đang chạy, là nghiêm trọng: việc P1, báo giám đốc, chưa cập nhật xong thì không quyết định bán được (quy tắc chặn này tự thêm, SOP không ghi).
- **Không tự làm:** không sửa giá trên Shopify, không hủy quyết định bán đã có, không đặt lại các mục C3 đã đạt. PR-SYS05-02 (AI phân tích tác động) được thay bằng danh sách tự liệt kê; danh mục asset F12 chưa có trong hệ thống.

## Thông báo trong ERP (2026-12-26)

Chuông trên thanh đầu trang: số chưa đọc, danh sách, bấm vào mở đúng việc / sản phẩm. Kiểm tra tin mới mỗi 30 giây khi tab đang hiện; có tin thì báo và làm mới các màn hình Vận hành.

- **Báo ai:** người phải làm bước tiếp theo hoặc bị ảnh hưởng, không báo người vừa thao tác. Giao việc / đổi hạn / kẹt / mở / hủy; chờ QC, chờ duyệt, trả lại, đã duyệt, hoàn tất; bàn giao gửi / nhận / trả / thu hồi và **ngừng dùng bản cũ** (phòng đã nhận mà phòng khác trả lại); sự cố; C2, C3 và quyết định ra mắt.
- **Nhắc hằng ngày từ 8:00** (giờ công ty): mỗi người tối đa một tin gộp việc trễ / đến hạn, chờ kiểm, chờ nhận, lỗi cần sửa; quản lý vận hành thêm một tin cả đội. Không có gì thì không gửi.
- Giữ 180 ngày. **Chưa có:** email / Zalo / Telegram, tự chọn loại thông báo, thông báo từ các module khác (nghỉ phép, mua hàng…) — hạ tầng dùng chung được.

## KPI & SLA (2026-12-26)

Thêm **Vận hành › KPI & SLA** theo KPI-SLA-01 V1.0: 17 KPI và 12 SLA thử nghiệm.

- **ERP tự tính 9 KPI và 8 SLA** theo người và tuần (thứ Hai) từ việc, nhật ký QC và sự cố. 8 KPI và 4 SLA còn lại (ảnh, video, checkout, ads…) ERP chưa có dữ liệu nên quản lý nhập số tuần kèm nguồn.
- **Công bằng:** loại việc bị chặn do C2 / việc trước / bên ngoài; SLA chỉ đếm giờ làm việc, trừ ngày nghỉ, và chỉ chạy khi việc làm được. Tuần chưa xong và mẫu dưới 5 không tính vào trung bình.
- **Duyệt:** Đề xuất → Đang đo → Giám đốc duyệt sau ít nhất 2 tuần đủ số liệu. Chưa duyệt thì màn hình ghi rõ là thử nghiệm. Không nối với điểm KPI nhân sự và lương.
- **Đang chờ quá hạn SLA:** danh sách việc đang quá giới hạn và người phải xử lý.
- **Thông báo quá hạn SLA:** báo người phải xử lý và cấp trên theo cột Escalation của KPI-SLA-01 (S01-01: Giám đốc; các SLA tự tính khác: Operations Manager). Kiểm tra 10 phút một lần, chỉ trong giờ làm việc; mỗi lần quá hạn báo một lần; nhiều việc cùng lúc gộp thành một tin. 4 SLA nhập tay không báo được.
- **Giới hạn:** việc có trước V25 không có lịch sử giờ nên không tính SLA; việc nhập từ Excel cũng vậy.

## Quy trình vận hành — đợt 2: điều phối giữa các phòng (2026-12-15)

Thêm **Vận hành › Điều phối / Bàn giao / Sự cố** và mục **C3 — Go-Live** trong trang sản phẩm (nguồn: SYS-04/05/06, F27, F28, RACI-01).

- **Bàn giao H01–H12:** chỉ giao kết quả đã duyệt, đúng tuyến phòng → phòng, cho một người nhận cụ thể. Người nhận kiểm 7 mục rồi nhận hoặc trả lại kèm lỗi. Việc chỉ Hoàn tất khi mọi phòng nhận đã xác nhận phiên bản hiện tại; một phòng trả lại thì các phòng khác cũng phải nhận bản mới.
- **Sự cố (F28):** lỗi tìm thấy khi QC / duyệt / nhận bàn giao thành sự cố của người làm; cũng báo được ngoài các bước đó. Người sửa ghi nguyên nhân và cách sửa, người khác kiểm lại mới đóng. Lỗi nghiêm trọng tự báo quản lý, không được bỏ qua. Còn lỗi nghiêm trọng / lớn thì không duyệt, không nhận được.
- **C3 (19 mục):** từng phòng xác nhận phần mình kèm biểu mẫu và bằng chứng; M1–W4 đạt → duyệt đăng web, đủ 19 → duyệt chạy Ads; người gửi không tự duyệt; giám đốc quyết định. Mục đã đạt bị hỏng thì phê duyệt và quyết định liên quan tự rơi. Thay công tắc tạm của đợt 1.
- **Điều phối:** ma trận phòng chờ phòng, danh sách cần xử lý (ai, lý do, hạn), tiến độ sản phẩm, tải theo phòng và theo người.
- **Khác với SOP:** H11 (Website → Fulfillment) dùng được kèm cảnh báo, dù SYS-05 ghi BLOCKED (CF-07). Không cho ra mắt khi sản phẩm còn lỗi nghiêm trọng.

## Quy trình vận hành — đợt 1 (2026-12-15)

Chuyển F01 (tab C2), F26 và F27 V1.1 từ Excel vào ERP: **Vận hành › Sản phẩm / Bảng việc / QC & duyệt / Đội vận hành**. Các lỗi Excel chỉ báo sau khi nhập nay bị chặn khi thao tác.

- **C2:** 13 mục; chỉ C2-04 được N/A; mục Thiếu phải ghi chú; C2-03 cần sản phẩm ERP có SKU; C2-09 và C2-13 chỉ người có quyền duyệt xác nhận; còn câu hỏi mở thì không gửi duyệt được; người gửi không tự duyệt. C2 xong → việc Content / Ảnh-Video / Web / Ads tự mở; mở lại C2 → các việc đang làm tự khóa.
- **Việc:** 7 trạng thái của F26 + Đã hủy (thay tab lưu trữ). Chặn tự QC, tự duyệt, sai quyền QC theo RACI (Ads chỉ WEB-12/13; Content chỉ MKT-IV trừ MKT-IV07), hạn trước ngày bắt đầu, phụ thuộc chưa duyệt hoặc vòng lặp, gửi QC không có link / phiên bản. Kẹt: chờ C2, chờ việc khác, **chờ bên ngoài** (mới, F26 không có).
- **QC & duyệt:** kết quả tính từ số lỗi; nhật ký chỉ ghi thêm (trigger DB); thứ tự tự kiểm → QC → duyệt → nghiệm thu bởi người khác → Hoàn tất.
- **Khác với Excel:** việc CNT/IMV/WEB/ADS bắt buộc gắn sản phẩm; QC không đạt phải mô tả lỗi (mã ISS của F28 sẽ có ở đợt 2); điều kiện đăng web / chạy Ads tạm do người duyệt xác nhận kèm mã C3 trong F27.

Còn thiếu từ đợt này: hồ sơ claim / FBV của F01.

### Bước tiếp theo — Phase 5 (Finance & CRM)
