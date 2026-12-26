# Báo cáo kiểm thử

_Phase 1–3 chạy ngày 2026-11-29, Phase 4 ngày 2026-12-01, trên Windows 11, Java 21.0.11, Node 26, Docker Desktop 29.9. Mọi kết quả là từ lần chạy thực tế._

## Thông báo quá hạn SLA (2026-12-26)

| Bộ test | Kết quả |
|---|---|
| Backend toàn bộ (`mvnw test`, 2 tiến trình; `ShopifyIT` chạy riêng vì dùng chung cổng 47613) | **152/152 PASS** (145 + 7) |
| Frontend typecheck / lint / Vitest | PASS / 0 lỗi / 25/25 |
| E2E trên image Docker (V27) | **11/11 PASS** trong một lượt |

- `WorkflowSlaAlertIT` (7): báo đúng người và đúng cấp trên, mỗi lần quá hạn một tin, vòng duyệt sau báo lại, chưa chỉ định người duyệt, ngoài giờ và ngày nghỉ, gộp nhiều việc, SLA ngừng dùng, lịch làm việc riêng của công ty.
- Chạy thật trên Docker bằng một công ty thử với giới hạn SLA rất nhỏ: bộ hẹn giờ tự gửi 2 tin, hiện ở chuông trên màn hình máy tính và điện thoại. Kiểm tra này làm một lần, không nằm trong bộ E2E.
- Lỗi cũ tìm thấy và đã sửa: lịch làm việc từ 5 ngày trở lên không lưu được (V27); giờ làm bị lệch khi máy chủ không chạy UTC.

## KPI & SLA (2026-12-26)

| Bộ test | Kết quả |
|---|---|
| Backend toàn bộ (`mvnw verify`) | **145/145 PASS** |
| Frontend typecheck / lint / Vitest | PASS / 0 lỗi / 25/25 |
| E2E trên image Docker (V25) | **11/11 PASS** trong một lượt |

- `WorkflowMetricIT` (6): giờ làm việc trừ đêm, cuối tuần và ngày lễ; loại trừ khi chờ C2 / bên ngoài; chờ việc trước; tuần chưa xong và mẫu nhỏ; duyệt sau 2 tuần chỉ bởi Giám đốc; ai thấy số của ai; nhập tay; sự cố nghiêm trọng; việc có trước V25.
- Đăng nhập giới hạn 10 lần mỗi tài khoản trong 15 phút: chạy E2E nhiều lượt liên tiếp sẽ bị chặn, cần chờ hết 15 phút.

## Nhập từ Excel (2026-12-26)

| Bộ test | Kết quả |
|---|---|
| Backend toàn bộ (`mvnw verify`) | **139/139 PASS** |
| Frontend typecheck / lint / Vitest | PASS / 0 lỗi / 25/25 |
| E2E trên image Docker (V24) | **10/10 PASS** (lượt trước `import.spec.ts` hỏng: lần đọc Excel đầu tiên sau khi API khởi động chậm, đo 1,6 giây khi máy rảnh so với 0,1–0,2 giây; đã nới mức chờ của bước đó) |

- `WorkflowImportIT` (5): F01 và F26 V1.0 / V1.1, nhập lại không trùng, xem trước không ghi gì, phụ thuộc và vòng lặp, chỉ quản lý được nhập, file hỏng và file nén bất thường.
- Xem trước file thật V1.0 trong công ty thử (không nhập): F01 có 1 sản phẩm và 7 câu hỏi nhập được; cả 14 dòng F26 là dòng mẫu nên bị bỏ qua.

## Thay đổi sau bàn giao (2026-12-26)

| Bộ test | Kết quả |
|---|---|
| Backend toàn bộ (`mvnw verify`) | **134/134 PASS** |
| Frontend typecheck / lint / Vitest | PASS / 0 lỗi / 24/24 |
| E2E trên image Docker (V23) | **9/9 PASS** (lượt trước đó 3 spec quá 5 giây chờ ở đăng nhập vì chạy cùng lúc với `mvnw verify`; nhật ký cho thấy đăng nhập thành công) |

- `WorkflowChangeIT` (2): liệt kê phòng đang dùng, không bỏ sót phòng, không tự duyệt, tạo việc, ai được báo, chặn ra mắt, cô lập công ty.
- `coordination.spec.ts`: R&D báo đổi giá, giám đốc duyệt, Website nhận tin và việc.

## Đăng nhập cùng lúc (2026-12-26)

Các lần đăng nhập cùng một tài khoản đúng cùng lúc từng bị trả 409, và lượt sai mật khẩu cùng lúc không được đếm đủ để khóa tài khoản. Nay dòng tài khoản được khóa khi xử lý đăng nhập nên chúng lần lượt chờ nhau.

- 3 test mới, đều hỏng trước khi sửa: đăng nhập 6 nơi cùng lúc, 5 lần sai cùng lúc phải khóa tài khoản, một mã 2FA gửi 3 lần cùng lúc chỉ vào được một lần.
- Backend toàn bộ **132/132 PASS**; E2E **9/9 PASS** trong một lượt với 3 worker dùng chung tài khoản.

## Thông báo (2026-12-26)

| Bộ test | Kết quả |
|---|---|
| Backend toàn bộ (`mvnw verify`) | **129/129 PASS** |
| Frontend typecheck / lint / Vitest / build | PASS / 0 lỗi / 24/24 / PASS |
| E2E trên image Docker (V22) | **9/9 PASS** (8 spec chạy 2 worker; `coordination.spec.ts` hỏng ở bước đăng nhập trong lần đó, chạy riêng thì đạt) |

- `WorkflowNotificationIT` (5): ai nhận tin ở từng bước việc, bàn giao, C2 và ra mắt; thao tác bị từ chối không báo ai; hộp thư riêng theo người và công ty; nhắc một lần mỗi ngày từ 8:00.
- `coordination.spec.ts`: người nhận thấy tin và bàn giao hiện ra mà không tải lại trang.
- Lỗi đăng nhập cùng lúc phát hiện trong lần chạy này: đã sửa, xem mục trên.

## Quy trình vận hành đợt 2: điều phối (2026-12-15)

| Bộ test | Kết quả |
|---|---|
| Backend toàn bộ (`mvnw verify`) | **124/124 PASS** |
| Frontend typecheck / lint / Vitest / build | PASS / 0 lỗi / 24/24 / PASS |
| E2E trên image Docker (V21 áp lên database có sẵn dữ liệu) | **9/9 PASS** (8 spec trong lần chạy toàn bộ; `coordination.spec.ts` hỏng lần đầu do selector của test, sửa rồi chạy lại riêng) |

- `CoordinationIT` (5): bàn giao và trả lại giữa nhiều phòng (SYS-05), vòng đời sự cố (T28), cổng C3 và quyết định ra mắt (T27-14…29), trang Điều phối, cô lập công ty.
- `coordination.spec.ts`: 4 tài khoản thật — giao → trả lại → sửa → kiểm lại → giao lại → nhận → Hoàn tất → C3 → duyệt web → quyết định.

## Quy trình vận hành đợt 1 + Tự fulfill đơn (2026-12-15)

| Bộ test | Kết quả |
|---|---|
| Backend toàn bộ (`mvnw verify`) | **119/119 PASS** |
| Frontend typecheck / lint / Vitest / build | PASS / 0 lỗi / 24/24 / PASS |
| E2E trên image Docker (V19–V20 áp lên database có sẵn dữ liệu) | **8/8 PASS** |

- `OperationsWorkflowIT` (7): các ca "Sai / Thiếu" của T01, T26, T27 thuộc phạm vi đợt 1 (C2, việc, QC); nay thao tác bị từ chối thay vì báo lỗi sau. Thêm: C2 xong tự mở việc, mở lại tự khóa; quá hạn theo giờ Việt Nam; cô lập công ty.
- `FulfillmentFlowIT` (2): đơn có cá nhân hóa và địa chỉ → bảng xử lý → gửi hàng → đẩy lên Shopify giả lập. **Chưa thử trên shop thật.**
- E2E `workflow.spec.ts` chỉ dùng một tài khoản; bước QC, duyệt, nghiệm thu bởi người thứ hai kiểm thử ở backend, chưa có E2E nhiều người.
- Lỗi đã sửa: giá gợi ý của nhà cung cấp bị mất khi gõ số lượng đúng lúc giá tải về; bảng chi tiết bên phải hẹp hơn thiết kế trên mọi màn hình.

## Phase 4 — Inventory & Procurement

| Bộ test | Lệnh | Kết quả |
|---|---|---|
| Backend toàn bộ (Phase 1–4) | `mvnw verify` (erp-backend) | **110/110 PASS**, BUILD SUCCESS |
| Frontend typecheck / lint | `npm run typecheck`, `npm run lint` | PASS / 0 lỗi (6 cảnh báo cũ, không có ở file mới) |
| Vitest | `npm test` | **24/24 PASS** |
| Production build | `npm run build` | PASS (42 route, thêm 8 trang Phase 4) |
| E2E trên image Docker production (V17–V18 áp lên database đang có dữ liệu thật của shop Shopify — 50 sản phẩm vẫn nguyên) | `npm run test:e2e` | **6/6 PASS** (Phase 1: 3, Phase 2: 1, Phase 3: 1, Phase 4: 1) |

### Backend Phase 4 (mới: 8 test + 1 unit)
| Lớp | Số test | Nội dung |
|---|---|---|
| `InventoryProcurementIT` | 8 | **Catalog:** danh mục cây (tên trùng không phân biệt hoa thường 409, chặn vòng lặp 422, không xóa danh mục đang dùng), thương hiệu, sản phẩm nội bộ 2 biến thể, SKU trùng khi tạo / thêm / sửa → `SKU_TAKEN`, đổi SKU, tìm biến thể, lọc theo danh mục. **Luồng #10 (nhập / xuất kho):** nhập 10 @100 với `requestId` → gửi lại trả cùng chứng từ, tồn không đổi; nhập 10 @200 → **BQ 150**, giá trị 3 000; xuất thiếu lý do 400, xuất vượt tồn 422, xuất 5 theo giá vốn 150; chuyển kho mang BQ sang kho đích; kho đích = kho nguồn 400; điều chỉnh −2; bật tồn âm → xuất xuống −1; sổ kho 4 bút toán, `tồn sau` khớp, tổng bút toán = tồn; **kiểm kê** (sổ sách 10 → đếm 7 → chốt: tồn 7, chốt lần 2 → `COUNT_CLOSED`); định giá 1 050 VND (bỏ kho âm); `UPDATE stock_movements` bị trigger chặn; ≥ 7 audit `inventory.*`. **Đồng thời:** 2 request xuất 6/10 song song → đúng một 201, một 422, còn 4. **Phân quyền theo kho:** Quản lý kho phạm vi kho A nhập được A, B → 403, chỉ thấy tồn và kho A; người mua không điều chỉnh / không nhập kho (403); công ty khác 404. **Fulfillment:** đơn Shopify (nhập qua `SalesImport`, biến thể ghép theo SKU) → số lượng Shopify 42 hiện cạnh tồn ERP; giữ 4/5 → khả dụng 1, xuất khác 2 bị chặn; giao 3 (lặp lại cùng `requestId` không trừ thêm) → tồn 2, giữ 1, 1 bút toán SALE; giao vượt → `OVER_FULFILLMENT`; đơn hủy trên Shopify → nhả hàng giữ, giữ lại → `ORDER_CANCELLED`. **Luồng #11 + quy trình mua hàng:** bảng giá NCC, người mua lập + gửi đề nghị; thủ kho không duyệt được (403); trưởng tài chính không lập được đề nghị (403); từ chối thiếu lý do 400; duyệt → tạo đơn mua (giá 55 000 từ bảng giá, 61 000 từ giá dự kiến, tổng 6 720 000), tạo lần 2 → `INVALID_STATUS`; phát hành; người mua không nhận hàng (403), thủ kho nhận 60 (lặp lại bỏ qua), nhận vượt → `OVER_RECEIPT`, tỷ giá ≠ 1 cho đơn VND → 400, nhận phần còn lại → RECEIVED, tồn 100/20, BQ 55 000; không hủy được đơn đã nhận; người mua không ghi thanh toán (403), trả vượt → `OVERPAYMENT`, trả 3 000 000 → PARTIAL, trả 3 720 000 → PAID + **COMPLETED**; đánh giá NCC 1 lần / đơn; không xóa NCC đã có đơn; dashboard; đủ audit từng giai đoạn. **Ngoại tệ:** đơn USD 2 × 199,99 = 399,98; nhận thiếu tỷ giá → `EXCHANGE_RATE_REQUIRED`; tỷ giá 25 400 → BQ 5 079 746 VND; đơn từ đề nghị chưa có giá → `PRICE_REQUIRED`; hủy đơn → đề nghị về APPROVED, đặt lại được. **Tự duyệt** → `SELF_APPROVAL_FORBIDDEN` |
| `ShopifySignaturesTest` | +1 | Thông báo lỗi job chỉ giữ dòng đầu của nguyên nhân gốc, không chứa câu SQL / dữ liệu; tối đa 300 ký tự |
| `MigrationIT`, `ModularityTest`, `CompanyRbacIT` | (cập nhật) | V1–V18, 110 quyền; 13 vai trò hệ thống; 20 module verify không vòng phụ thuộc |

### Frontend Phase 4
- **E2E `phase4.spec.ts`** (UI thật, API thật, công ty mới): tạo kho → tạo sản phẩm nội bộ có SKU → phiếu nhập 10 @120 000 → trang Tồn kho hiện khả dụng 10, Sổ kho có +10 → tạo NCC + bảng giá 100 000 → lập đề nghị mua và gửi duyệt → tạo đơn mua (đơn giá **tự gợi ý từ bảng giá NCC**) → phát hành → nhận toàn bộ → ghi nhận thanh toán 1 000 000 → đơn **Hoàn tất / Đã trả đủ** → tồn 20, giá vốn BQ **110 000** → dashboard mua hàng hiện NCC.

### Lỗi thật phát hiện & đã sửa trong Phase 4
- Jackson 3 từ chối body thiếu trường kiểu nguyên thủy (`boolean allowNegative`, `int quantity`…) → 400 "Malformed request": đổi sang kiểu wrapper + `@NotNull` ở mọi request record mới.
- `VariantInfo.label()` (phương thức, không phải thành phần record) không được serialize → endpoint lookup trả record riêng có `label`.
- Khóa i18n `orders.*` của đơn mua trùng với đơn bán hàng → đổi sang `purchaseOrders.*`.
- Thanh điều hướng: `/procurement` khớp mọi trang con → chọn mục cụ thể nhất (`findNavItem`).

### Giới hạn
- Chưa đẩy tồn kho / fulfillment lên Shopify (cần scope ghi); ERP chỉ đọc số lượng Shopify để đối chiếu.
- Chưa có load test cho khóa dòng tồn kho dưới tải cao (Phase 7).

## Phase 3 — Shopify & Commerce

| Bộ test | Lệnh | Kết quả |
|---|---|---|
| Backend toàn bộ (Phase 1–3) | `mvnw verify` (erp-backend) | **101/101 PASS** |
| Frontend typecheck / lint | `npm run typecheck`, `npx eslint src` | PASS / 0 lỗi (6 cảnh báo cũ) |
| Vitest | `npm test` | **24/24 PASS** |
| Production build | `npm run build` | PASS (34 route) |
| E2E trên image Docker production (V14–V15 áp lên database đang có dữ liệu Phase 1–2) | `npm run test:e2e` | **5/5 PASS** (Phase 1: 3, Phase 2: 1, Phase 3: 1) |
| **Kết nối Shopify thật (luồng #8)** | thủ công 2026-12-01 | **PASS** — OAuth trên shop thật, 8 webhook đăng ký, full sync 50 sản phẩm / 1 284 biến thể / 3 khách hàng / 1 đơn hàng |

### Backend Phase 3 (mới: 11 test)
| Lớp | Số test | Nội dung |
|---|---|---|
| `ShopifySignaturesTest` | 4 | Regex shop neo 2 đầu (chặn `evil.com/x.myshopify.com`), chuẩn hóa tên miền; HMAC callback **hex** trên tham số đã sắp xếp; HMAC webhook **base64** trên byte thô (JSON đã định dạng lại không khớp); thời gian chờ throttle theo bucket; backoff job; bộ lọc `updated_at` |
| `ShopifyIT` | 7 | Chạy với `FakeShopify` (HTTP server trong tiến trình test). **OAuth:** sai HMAC, state của người khác, state dùng lại (replay), timestamp cũ, shop khác state → bị từ chối và **không đổi code**; nhân viên không bắt đầu được (403). **Kết nối + đồng bộ:** yêu cầu `expiring=1`, token lưu mã hóa `v1:` (không chứa `shpat_`/`shprt_`), API không trả token, webhook được đăng ký; 2 sản phẩm/3 biến thể/2 khách/2 đơn, dòng hàng liên kết biến thể nội bộ; đồng bộ toàn bộ lần 2 **không tạo trùng**; dashboard doanh thu 497.000. **Đa cửa hàng:** cửa hàng thứ 2 cùng SKU/email → không thêm sản phẩm/khách, thêm niêm yết/liên kết. **Webhook:** sai HMAC 401 không lưu; giao lặp cùng `X-Shopify-Webhook-Id` → 1 sự kiện, 1 job; xử lý bất đồng bộ cập nhật đơn sang REFUNDED, tỷ lệ hoàn 50%; `customers/redact` xóa PII khách + email đơn, payload bị xóa; `app/uninstalled` xóa token, cửa hàng DISCONNECTED, chặn đồng bộ; `shop/redact` sau gỡ vẫn tìm thấy shop, xóa kết nối và PII. **Token:** access hết hạn → refresh bằng refresh token hiện tại, lần sau dùng refresh token **đã xoay**; throttle 2 lần → chờ rồi thành công. **Job lỗi:** HTTP 500 → QUEUED với backoff, hết 5 lần → FAILED, xuất hiện ở dashboard, chạy lại thủ công → SUCCEEDED. **Cô lập:** Trưởng kinh doanh phạm vi cửa hàng A chỉ thấy cửa hàng/đơn của A (B → 403, không ngắt được kết nối); công ty khác 404/rỗng; shop đã kết nối không kết nối lại ở nơi khác (409); ngắt kết nối thu hồi ở Shopify |
| `MigrationIT`, `ModularityTest` | (cập nhật) | V1–V15, 85 quyền; 18 module verify không vòng phụ thuộc |

### Frontend Phase 3
- **E2E `phase3.spec.ts`**: công ty mới → trang Cửa hàng hiển thị **BLOCKED** (máy chủ chưa cấu hình app Shopify) và nút kết nối bị khóa → bảng điều khiển đồng bộ → trạng thái rỗng Đơn hàng/Sản phẩm → tạo khách hàng nội bộ → email trùng bị từ chối với thông báo tiếng Việt.

### Giới hạn
- Tên trường GraphQL theo tài liệu 2026-10; một số (vd `defaultEmailAddress { emailAddress }`, `numberOfOrders` dạng chuỗi) cần xác nhận trên store thật khi có credentials.
- Luồng OAuth trên trình duyệt thật đã chạy 2026-12-01 với shop thật. Lần đồng bộ đầu lỗi `value too long for type character varying(10000)` (mô tả sản phẩm dài) → sửa bằng V16; FakeShopify nay trả mô tả > 10 000 ký tự; job tự retry và thành công. Webhook do Shopify thật gửi chưa được kiểm thử.
- Chưa có test tải/đồng bộ shop rất lớn (bulk operations chưa dùng).

## Phase 2 — HRM & Projects

| Bộ test | Lệnh | Kết quả |
|---|---|---|
| Backend toàn bộ (Phase 1 + 2: unit, integration Testcontainers, Modulith verify) | `mvnw verify` (erp-backend) | **90/90 PASS** |
| Frontend typecheck | `npm run typecheck` | PASS |
| Frontend lint | `npx eslint src` | 0 lỗi, 6 cảnh báo `react-hooks/incompatible-library` (React Hook Form `watch`, đã chấp nhận từ Phase 1) |
| Vitest | `npm test` | **24/24 PASS** |
| Production build | `npm run build` | PASS (28 route) |
| Docker images + migration nâng cấp | `docker compose --profile app up -d --build --wait` | PASS — V5–V13 áp thành công lên database **đang có dữ liệu Phase 1**, mọi container healthy |
| E2E Playwright trên **image Docker production** (localhost:3000) | `npm run test:e2e` | **4/4 PASS** (3 Phase 1 + 1 Phase 2) |

### Backend Phase 2 (mới: 23 test)
| Lớp | Số test | Nội dung |
|---|---|---|
| `OrganizationEmployeesIT` | 5 | Cây phòng ban, mã trùng 409, chống vòng 422, xóa khi còn con/nhân viên 409, sơ đồ tổ chức + headcount, chức danh; **Trưởng phòng theo phạm vi chỉ thấy nhân viên phòng mình (kể cả phòng con)**, 403 với phòng khác; thông tin nhạy cảm ẩn với Trưởng phòng, HR sửa được, **CCCD lưu mã hóa `v1:`**, không xuất hiện trong audit và CSV; nhân viên thường 403; tự phục vụ (xem hồ sơ, sửa liên hệ, không sửa được hồ sơ HR); liên kết tài khoản trùng 409; vòng quản lý 422; nghỉ việc cần ngày; gán vai trò phạm vi phòng ban + xóa phòng ban gỡ gán vai trò |
| `HrWorkflowIT` | 6 | Chấm công vào/ra theo múi giờ công ty (đi muộn), chấm 2 lần 409, chấm công thủ công cần lý do + audit, không cho ngày tương lai, tổng hợp; **đơn nghỉ: duyệt bởi Trưởng phòng đúng phạm vi**, trùng ngày 409, không ngày làm việc 422, Trưởng phòng khác 403, từ chối cần lý do, số ngày phép còn lại, vượt định mức 422, **không tự duyệt**, nhân viên không thu hồi đơn đã duyệt; **kỳ lương**: HR không có quyền lương, tính lương có nghỉ không lương (38.000.000 gross, 4.200.000 BH, 2.010.000 thuế, 31.790.000 thực lĩnh), thưởng tính lại, Kế toán gửi duyệt nhưng không duyệt được (403), Trưởng tài chính duyệt, khóa sau duyệt, phiếu lương tự phục vụ, xuất CSV, đánh dấu đã chi, **audit không chứa số tiền**; **người gửi không tự duyệt kỳ lương** (422), trả lại có lý do, kỳ trùng 409; KPI: nhân viên không tự giao, Trưởng phòng giao, nhân viên tự cập nhật, điểm có trọng số 68.0; **cô lập tenant** cho nhân viên/phòng ban/đơn nghỉ/kỳ lương/lương (404) và payload tham chiếu phòng ban công ty khác bị từ chối |
| `ProjectsTasksIT` | 4 | Nhân viên không tạo được dự án; PM tạo dự án, thêm MEMBER/VIEWER; **thành viên tạo và giao việc** (WEB-1); VIEWER bình luận được nhưng không tạo/chuyển; người ngoài dự án 404; giao cho người ngoài dự án 400; MEMBER chuyển TODO→IN_PROGRESS→IN_REVIEW nhưng **không được DONE (422)**, PM hoàn thành; tiến độ dự án; lịch sử; phụ thuộc chống vòng + chặn hoàn thành; công việc con (1 cấp) chặn hoàn thành cha; checklist; **Kanban move** sắp xếp lại cột, MEMBER không kéo việc của người khác (403); dự án đã đóng chỉ đọc; không xóa dự án có việc; AUDITOR chỉ đọc; phạm vi PROJECT không hợp lệ 400; cô lập tenant dự án/công việc/bình luận |
| `PayrollCalculatorTest` | 5 | Thuế lũy tiến qua mọi bậc, tháng đủ công có người phụ thuộc + phụ cấp không chịu thuế, làm tròn HALF_UP theo VND, thu nhập tính thuế không âm, trần BH, kiểm tra biểu thuế |
| `HrDomainTest` | 3 | Ngày công (cuối tuần, ngày lễ, T2–T7), điểm KPI có trần và bỏ KPI hủy, luật chuyển trạng thái công việc |
| `MigrationIT`, `ModularityTest`, `CompanyRbacIT` | (cập nhật) | 66 quyền; 13 module verify không vòng phụ thuộc |

### Frontend Phase 2
- `features/hr/hr.test.ts` (4): dựng cây phòng ban, schema phòng ban, nhân viên nghỉ việc cần ngày, định dạng giờ/kỳ.
- **E2E `phase2.spec.ts`** (dữ liệu thật, image production): tạo công ty → phòng ban → sơ đồ tổ chức → nhân viên → sửa CCCD (hiển thị cho Owner) → đơn nghỉ thay nhân viên → **duyệt từ hàng chờ** → thiết lập lương → **tạo kỳ lương** (1 phiếu) → gửi duyệt → nút Duyệt không hiển thị cho người gửi (tách biệt nhiệm vụ) → tạo dự án → thêm công việc trên Kanban (WEB-1) → **chuyển cột** → bình luận → lịch sử có "đã chuyển trạng thái".

### Lỗi thật phát hiện & đã sửa trong Phase 2
- `Map.of().get(null)` ném NPE khi nhân viên chưa có chức danh/quản lý → dùng `HashMap` (test tạo nhân viên).
- PostgreSQL không suy ra kiểu tham số ngày `null` (`? is null`) → cờ boolean/giá trị biên thay cho tham số ngày null.
- Jackson 3 từ chối thiếu trường nguyên thủy (`boolean halfDay`, `int dependents`…) → dùng kiểu bao (`Boolean`, `Integer`).
- **CORS trên stack Docker:** truy cập trực tiếp `http://localhost:3000` bị API từ chối (403) vì origin không có trong allowlist (ảnh hưởng cả Phase 1 trên Docker; smoke test Phase 1 bằng curl không gửi Origin nên không lộ) → thêm `ERP_CORS_ALLOWED_ORIGINS` (mặc định `https://localhost,http://localhost:3000`).

### Giới hạn / chưa kiểm chứng
- Kéo thả Kanban bằng chuột chưa có test tự động (E2E dùng menu "Chuyển sang" cùng API `move`; logic sắp xếp được test ở backend). Bố cục giao diện Phase 2 chưa được rà soát trực quan bằng ảnh chụp.
- CI GitHub Actions chưa chạy (chưa có remote); Caddy/Prometheus chưa khởi động thử.
- Giá trị thuế/BH mặc định chưa được kế toán xác nhận.

---


## Phase 1 — Foundation

| Bộ test | Lệnh | Kết quả |
|---|---|---|
| Backend unit + integration + Modulith | `mvnw verify` (erp-backend) | **67/67 PASS** |
| Frontend typecheck | `npm run typecheck` | PASS |
| Frontend lint | `npx eslint src` | 0 lỗi, 2 cảnh báo (xem dưới) |
| Frontend component/form/API-client | `npm test` (Vitest) | **20/20 PASS** |
| Frontend production build | `npm run build` | PASS (12 route) |
| E2E Playwright (stack thật: Next dev + API + Postgres + Redis) | `npm run test:e2e` | **3/3 PASS** |
| Docker images | `docker compose --profile app build` | PASS (api 458 MB, web 303 MB) |
| Smoke test stack Docker (profile prod) | `docker compose --profile app up --wait` + curl qua Next proxy | PASS (api/web/postgres/redis healthy, login + /me/companies OK) |
| Kiểm tra thủ công trên trình duyệt | — | Đăng nhập bootstrap admin → bắt buộc đổi mật khẩu → tạo công ty → dashboard → tạo chi nhánh → thêm thành viên mới với vai trò Nhân viên: OK |

## Backend (Testcontainers PostgreSQL 18 + Redis 8, Spring Security filter chain thật)

| Lớp | Số test | Nội dung |
|---|---|---|
| `TotpServiceTest` | 5 | Vector RFC 6238, Base32, cửa sổ ±1, chống replay, otpauth URI |
| `PasswordPolicyTest` | 4 | Độ dài, chữ+số, không chứa tên email |
| `SecretEncryptorTest` | 4 | AES-GCM round-trip, IV ngẫu nhiên, phát hiện sửa đổi, sai khóa |
| `PermissionEvaluatorTest` | 5 | `manage` bao hàm, grant toàn công ty vs chi nhánh, super admin, thiếu tenant |
| `AuditCsvTest` | 1 | Quote RFC 4180, chống formula injection |
| `ModularityTest` | 3 | Phát hiện module, `ApplicationModules.verify()`, sinh tài liệu module |
| `MigrationIT` | 5 | Migration sạch, 21 quyền seed, audit append-only, trigger chặn gán vai trò khác tenant, email lowercase |
| `AuthenticationIT` | 14 | Cookie HttpOnly/SameSite, không lộ hash/secret, 401, khóa sau 5 lần sai (423), email không tồn tại trả cùng lỗi, rate limit 429, CSRF (thiếu/sai token 403, luồng double-submit thật), logout, bắt buộc đổi mật khẩu, đổi mật khẩu thu hồi phiên khác, Super Admin vô hiệu hóa → thu hồi phiên + chặn đăng nhập, chặn non-admin, bootstrap admin, lỗi validation dạng problem+json |
| `MfaIT` | 6 | Secret lưu mã hóa, đăng nhập 2 bước + phiên chờ chưa được xác thực + xoay session id + chống replay mã, verify khi không có phiên chờ, quá 5 lần sai, recovery code dùng 1 lần, tắt MFA cần mật khẩu + mã |
| `CompanyRbacIT` | 13 | Chỉ Super Admin tạo công ty, mã trùng 409, Owner + 12 vai trò, CRUD chi nhánh + optimistic lock + mã trùng + tìm tiếng Việt + sort allowlist, nhân viên chỉ đọc (403), vai trò phạm vi chi nhánh, chống leo thang đặc quyền, quyền không tồn tại/vai trò hệ thống/vai trò đang dùng, giữ Owner cuối cùng, tạm khóa thu hồi truy cập ngay, cập nhật công ty + chính sách bắt buộc MFA, audit + xuất CSV, dashboard số liệu thật |
| `TenantIsolationIT` | 7 | Đổi header sang công ty khác → 403 trên mọi endpoint, ID của tenant khác → 404 (get/update/delete chi nhánh, thành viên, vai trò), ID ngoại lai trong payload bị từ chối, danh sách công ty/audit chỉ của tenant mình, người dùng thuộc 2 công ty chỉ thấy dữ liệu công ty đang chọn, bị xóa khỏi công ty mất quyền ngay trên phiên cũ, header thiếu/sai |

**Lỗi thật được test phát hiện và đã sửa:** hạ cấp Owner cuối cùng (bỏ vai trò OWNER của chính mình) từng thành công vì kiểm tra chạy sau khi đã xóa assignment — đã sửa trong `MembershipService.replaceRoles` (test `companyMustKeepAnActiveOwner`).

## Frontend (Vitest + Testing Library, jsdom)
- `lib/api.test.ts` (4): header CSRF + `X-Company-Id`, `noCompany`, parse problem details → `ApiError`, tự lấy CSRF token khi thiếu.
- `lib/i18n/i18n.test.ts` (3): mặc định tiếng Việt, nội suy, fallback en→vi.
- `features/forms.test.ts` (5): schema Zod khớp ràng buộc backend (login, mật khẩu, chi nhánh, công ty, vai trò).
- `features/auth/login-form.test.tsx` (4): validation phía client, lỗi backend được dịch, chuyển sang bước MFA và đăng nhập, chuyển hướng bắt buộc đổi mật khẩu.
- `components/common/data-table.test.tsx` (4): sort phía server, empty/error state, chọn tất cả cho bulk action, phân trang.

## E2E (Playwright, Chromium, dữ liệu thật)
1. Trang được bảo vệ chuyển về `/login` khi chưa đăng nhập.
2. Sai mật khẩu hiển thị lỗi tiếng Việt.
3. Super Admin tạo công ty mới → dashboard của công ty → tạo chi nhánh → Ctrl+K tìm thấy chi nhánh qua API → audit có `branch.created` → **chuyển sang công ty khác không còn thấy chi nhánh** → đăng xuất, phiên bị hủy phía server.

## Ánh xạ với 14 luồng bắt buộc
| # | Luồng | Trạng thái |
|---|---|---|
| 1 | Đăng nhập và MFA | ✅ AuthenticationIT, MfaIT, LoginForm test, E2E |
| 2 | Tạo công ty, tạo phòng ban | ✅ CompanyRbacIT, OrganizationEmployeesIT, E2E phase2 |
| 3 | Tạo nhân viên, cấp quyền | ✅ OrganizationEmployeesIT (phạm vi phòng ban, quyền thông tin nhạy cảm), E2E phase2 |
| 4 | Ngăn truy cập dữ liệu công ty khác | ✅ TenantIsolationIT (7), MigrationIT trigger |
| 13 | Đổi công ty không rò rỉ dữ liệu | ✅ TenantIsolationIT + E2E |
| 5 | Tạo và giao công việc | ✅ ProjectsTasksIT, E2E phase2 |
| 6 | Tạo và duyệt đơn nghỉ | ✅ HrWorkflowIT, E2E phase2 |
| 7 | Tạo và duyệt kỳ lương | ✅ HrWorkflowIT (duyệt bởi người khác, tách biệt nhiệm vụ); E2E phase2 tạo + gửi duyệt |
| 8 | Kết nối Shopify với môi trường kiểm thử hợp lệ | **PASS** (shop thật, 2026-12-01, thủ công) + FakeShopify trong ShopifyIT |
| 9 | Đồng bộ đơn hàng | ✅ ShopifyIT (đồng bộ toàn bộ, gia tăng, webhook) |
| 14 | Idempotency webhook/jobs | ✅ ShopifyIT (webhook id trùng, đồng bộ lại không tạo trùng, job pending duy nhất) |
| 10 | Nhập/xuất kho | ✅ InventoryProcurementIT (nhập, xuất, chuyển, điều chỉnh, kiểm kê, giá vốn BQ, chính sách tồn âm, idempotency, đồng thời), E2E phase4 |
| 11 | Purchase Request → Purchase Order | ✅ InventoryProcurementIT (duyệt bởi người khác, tách nhiệm vụ, nhận hàng, thanh toán, hoàn tất, ngoại tệ), E2E phase4 |
| 12 | Thu chi và báo cáo lợi nhuận | Phase 5 |

## Giới hạn / chưa kiểm chứng
- **GitHub Actions CI** (`.github/workflows/ci.yml`) đã viết nhưng **chưa chạy** — repo chưa có remote GitHub.
- E2E chạy với Next **dev server**; với image Docker chỉ mới smoke test bằng curl (chưa chạy Playwright trên image).
- Caddy HTTPS (`--profile proxy`) và Prometheus (`--profile monitoring`) chưa được khởi động thử.
- Profile `storage` (MinIO): không pull được image `minio/minio` / `quay.io/minio/minio` (registry từ chối truy cập ẩn danh) — cần chọn image S3 khác trước Phase 6.
- Chưa có load test, chưa có security review độc lập (Phase 7).
- 2 cảnh báo lint chấp nhận được: `<img>` cho QR (data URL, `next/image` không có lợi ích) và React Compiler bỏ qua component dùng `form.watch` của React Hook Form.
