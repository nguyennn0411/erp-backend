# API — v1

_Cập nhật: Phase 3. OpenAPI đầy đủ: `/v3/api-docs`, Swagger UI `/swagger-ui.html` (bật khi `ERP_API_DOCS_PUBLIC=true`, tắt ở profile prod)._

**Xác thực:** cookie `ERP_SESSION`. **CSRF:** mọi POST/PUT/PATCH/DELETE gửi header `X-XSRF-TOKEN` = cookie `XSRF-TOKEN` (lấy bằng `GET /auth/csrf`). **Tenant:** endpoint theo công ty cần header `X-Company-Id` (thiếu → `400 COMPANY_CONTEXT_REQUIRED`; không có quyền truy cập → `403 COMPANY_ACCESS_DENIED`). **Lỗi:** RFC 9457 + `code`.

Cột "Quyền": kiểm tra ở backend; `manage` của cùng resource luôn thỏa.

## Auth — `/api/v1/auth` (công khai trừ logout)
| Method | Path | Mô tả |
|---|---|---|
| GET | `/csrf` | Phát cookie CSRF |
| GET | `/session` | `{authenticated, user}` — không bao giờ 401 |
| POST | `/login` | `{email,password}` → `{status: AUTHENTICATED|MFA_REQUIRED, user}`; lỗi `INVALID_CREDENTIALS` 401, `ACCOUNT_LOCKED` 423, `ACCOUNT_DISABLED` 403, `RATE_LIMITED` 429 |
| POST | `/mfa/verify` | `{code}` hoặc `{recoveryCode}`; lỗi `MFA_INVALID_CODE`, `MFA_SESSION_EXPIRED`, `MFA_TOO_MANY_ATTEMPTS` |
| POST | `/logout` | Hủy phiên (204) |

## Account (người dùng hiện tại) — `/api/v1/account`
| Method | Path | Mô tả |
|---|---|---|
| GET | `` | Hồ sơ, trạng thái MFA, số recovery code còn lại |
| PATCH | `` | `{fullName, locale}` |
| POST | `/password` | `{currentPassword,newPassword}` → 204, thu hồi các phiên khác |
| GET | `/password-policy` | Chính sách mật khẩu |
| POST | `/mfa/setup` | `{secret, otpauthUri}` |
| POST | `/mfa/enable` | `{code}` → `{recoveryCodes[10]}` |
| POST | `/mfa/disable` | `{password, code}` |
| POST | `/mfa/recovery-codes` | `{password, code}` → mã mới |

## Platform (Super Admin) — `/api/v1/admin/users`
| GET | `?q&page&size&sort` | Danh sách tài khoản |
|---|---|---|
| PATCH | `/{id}/status` | `{status: ACTIVE|DISABLED}` (DISABLED thu hồi mọi phiên) |
| POST | `/{id}/unlock` | Mở khóa đăng nhập |

## Companies — `/api/v1/companies`
| Method | Path | Quyền | Mô tả |
|---|---|---|---|
| POST | `` | Super Admin (hoặc `ERP_COMPANY_SELF_SERVICE=true`) | Tạo công ty; người tạo thành Owner; 201 |
| GET | `/current` | `company:read` | Hồ sơ + cấu hình |
| PUT | `/current` | `company:update` (+`company:manage` để đổi `requireMfa`) | Cập nhật, cần `version` |

## Branches — `/api/v1/branches`
| Method | Path | Quyền |
|---|---|---|
| GET | `?q&status&page&size&sort=code|name|status|createdAt` | `branch:read` (toàn công ty, hoặc chỉ các chi nhánh được gán phạm vi) |
| GET | `/{id}` | `branch:read` @ chi nhánh |
| POST | `` | `branch:create` |
| PUT | `/{id}` | `branch:update` @ chi nhánh, cần `version` |
| DELETE | `/{id}` | `branch:delete` (gỡ luôn các gán vai trò theo chi nhánh) |

## Access — `/api/v1`
| Method | Path | Quyền | Mô tả |
|---|---|---|---|
| GET | `/me/companies` | đăng nhập | Công ty có thể chuyển sang |
| GET | `/me/access` | thành viên | Vai trò, quyền hiệu lực, grant theo phạm vi |
| GET | `/members?q&status&roleId&page&size&sort=fullName|email|status|joinedAt|lastLoginAt` | `member:read` | |
| GET | `/members/{id}` | `member:read` | |
| POST | `/members` | `member:create` (+ chống leo thang) | Thêm user có sẵn theo email, hoặc tạo user mới (`fullName`, `initialPassword`, buộc đổi mật khẩu) |
| PATCH | `/members/{id}` | `member:update` | `{jobTitle, status, version}` |
| PUT | `/members/{id}/roles` | `member:update` (+ chống leo thang, giữ ≥1 Owner) | `{roles:[{roleId, scopeType, scopeId}], version}` |
| DELETE | `/members/{id}` | `member:delete` | |
| GET | `/permissions` | `role:read` | Danh mục quyền |
| GET | `/roles`, `/roles/{id}` | `role:read` | Kèm số thành viên |
| POST | `/roles` | `role:create` | |
| PUT | `/roles/{id}` | `role:update` | OWNER bất biến (422) |
| DELETE | `/roles/{id}` | `role:delete` | Không xóa vai trò hệ thống / đang dùng |

## Audit — `/api/v1/audit-logs`
| GET | `?action(prefix)&resourceType&actorId&from&to&page&size&sort` | `audit:read` |
|---|---|---|
| GET | `/export` (CSV UTF-8, tối đa 50.000 dòng) | `audit:export` |

## Dashboard — `/api/v1/dashboard/summary` (`dashboard:read`)
Thành viên (tổng/hoạt động/tạm khóa/đã bật MFA), số vai trò, chi nhánh, tỷ lệ 2FA, 10 hoạt động gần nhất (nếu có `audit:read`). Không có số liệu của module chưa triển khai.

## Actuator (cổng nội bộ 8081)
`/actuator/health` (+ `/liveness`, `/readiness`), `/actuator/info`, `/actuator/prometheus`, `/actuator/modulith`.

---

# Phase 2 — HRM & Projects

Phạm vi "@phòng ban" = quyền gán toàn công ty **hoặc** gán theo phòng ban của nhân viên (bao gồm phòng ban con). "self" = nhân viên liên kết với tài khoản hiện tại.

## Organization
| Method | Path | Quyền |
|---|---|---|
| GET | `/departments?q&status&parentId&page&size&sort`, `/departments/all`, `/departments/{id}` | `department:read` (bất kỳ phạm vi) |
| POST / PUT / DELETE | `/departments`, `/departments/{id}` | `department:create/update/delete` (đổi phòng ban cha cần quyền toàn công ty); lỗi `DEPARTMENT_CYCLE` 422, `DEPARTMENT_HAS_CHILDREN`/`DEPARTMENT_IN_USE` 409 |
| GET / POST / PUT / DELETE | `/positions`, `/positions/{id}` | `position:*` |
| GET | `/org-chart` | `department:read` — cây phòng ban + người quản lý + số nhân sự |

## Employees
| Method | Path | Quyền |
|---|---|---|
| GET | `/employees?q&departmentId&status&type&page&size&sort` | `employee:read` @phòng ban (danh sách đã lọc theo phạm vi) |
| GET | `/employees/{id}` | `employee:read` @phòng ban hoặc self; `privateInfo` chỉ khi `employee_private:read`/self, kèm `privateAccess` NONE/READ/WRITE |
| POST | `/employees` `{work, privateInfo?}` | `employee:create` @phòng ban (+`employee_private:update` nếu có privateInfo) |
| PUT | `/employees/{id}` | `employee:update` @phòng ban cũ và mới, cần `version` |
| PUT | `/employees/{id}/private` | `employee_private:update` @phòng ban |
| DELETE | `/employees/{id}` | `employee:delete`; `EMPLOYEE_IN_USE` nếu đã có dữ liệu HR |
| GET | `/employees/export` | `employee:export` — CSV, không có dữ liệu nhạy cảm/lương |
| GET / PUT | `/me/employee`, `/me/employee/contact` | self |

## Attendance
| Method | Path | Quyền |
|---|---|---|
| POST | `/me/attendance/check-in`, `/me/attendance/check-out` | self (giờ server, múi giờ công ty, đi muộn theo lịch) |
| GET | `/me/attendance?from&to` | self |
| GET | `/attendance?from&to&employeeId&departmentId&status&page`, `/attendance/summary?from&to&departmentId` | `attendance:read` @phòng ban |
| POST / PUT / DELETE | `/attendance`, `/attendance/{id}` | `attendance:create/update/delete` @phòng ban; `note` (lý do) bắt buộc, không cho ngày tương lai |
| GET / PUT | `/attendance/schedule` | thành viên / `attendance:manage` |
| GET / POST / DELETE | `/attendance/holidays?year`, `/attendance/holidays/{id}` | thành viên / `attendance:manage` |

## Leave
| Method | Path | Quyền |
|---|---|---|
| GET / POST / PUT / DELETE | `/leave/types` | thành viên / `leave:manage` |
| POST | `/leave/requests` `{employeeId?, leaveTypeId, startDate, endDate, halfDay, reason}` | self (employeeId null) hoặc `leave:create` @phòng ban; lỗi `LEAVE_OVERLAP` 409, `LEAVE_QUOTA_EXCEEDED`/`NO_WORKING_DAYS`/`LEAVE_CROSSES_YEAR` 422 |
| GET | `/leave/requests?status&employeeId&departmentId&from&to` | `leave:read` @phòng ban |
| GET | `/leave/approvals` | `leave:approve` @phòng ban (không gồm đơn của chính mình) |
| POST | `/leave/requests/{id}/approve`, `/reject` (`note` bắt buộc) | `leave:approve` @phòng ban; `SELF_APPROVAL_NOT_ALLOWED` 422 |
| POST | `/leave/requests/{id}/cancel` | self (đơn chờ) hoặc người duyệt (thu hồi đơn đã duyệt) |
| GET | `/leave/balances?employeeId&year`, `/me/leave/requests`, `/me/leave/balances?year` | `leave:read` / self |

## Payroll (chỉ quyền `payroll:*` toàn công ty; không ghi số tiền vào audit)
| Method | Path | Quyền |
|---|---|---|
| GET / PUT | `/payroll/policy` | `payroll:read` / `payroll:manage` (biểu thuế được kiểm tra hợp lệ) |
| GET / PUT | `/payroll/compensations`, `/payroll/compensations/{employeeId}` | `payroll:read` / `payroll:update` |
| GET / POST | `/payroll/runs` | `payroll:read` / `payroll:create`; `PAYROLL_PERIOD_EXISTS` 409 |
| GET / DELETE | `/payroll/runs/{id}` | `payroll:read` / `payroll:delete` (chỉ nháp) — chi tiết gồm phiếu lương và nhân viên chưa có lương |
| POST | `/payroll/runs/{id}/recalculate`, `/submit`; PUT `/payroll/runs/{id}/lines/{lineId}` | `payroll:update` (chỉ nháp) |
| POST | `/payroll/runs/{id}/approve`, `/reject`, `/mark-paid` | `payroll:approve`; người gửi duyệt không thể duyệt |
| GET | `/payroll/runs/{id}/export` | `payroll:export` (CSV) |
| GET | `/me/payslips` | self — chỉ kỳ đã duyệt/đã chi |

## KPI
| Method | Path | Quyền |
|---|---|---|
| GET | `/kpi/goals?period&employeeId&departmentId&status` | `kpi:read` @phòng ban hoặc self |
| POST / PUT / DELETE | `/kpi/goals`, `/kpi/goals/{id}` | `kpi:create/update/delete` @phòng ban |
| POST / GET | `/kpi/goals/{id}/check-ins` | cập nhật: `kpi:update` @phòng ban hoặc self (KPI đang thực hiện) |
| GET | `/kpi/scores?period&departmentId`, `/me/kpi?period` | `kpi:read` / self |

## Projects & Tasks (vai trò dự án: VIEWER < MEMBER < MANAGER)
| Method | Path | Yêu cầu |
|---|---|---|
| GET | `/projects?q&status` | dự án mình tham gia (tất cả nếu `project:read`) |
| POST | `/projects` | `project:create`; người tạo/phụ trách là MANAGER |
| GET / PUT / DELETE | `/projects/{id}` | VIEWER / MANAGER / `project:delete` (`PROJECT_HAS_TASKS` 409); dự án không thấy được → 404 |
| GET / PUT / DELETE | `/projects/{id}/members`, `/members/{userId}` | VIEWER / MANAGER |
| GET / POST / PUT / DELETE | `/projects/{id}/milestones` | VIEWER / MANAGER |
| GET | `/projects/{id}/board` | VIEWER — 5 cột Kanban |
| POST | `/projects/{id}/tasks` `{task, parentId?, status?, assigneeIds?}` | MEMBER; người được giao phải là thành viên dự án |
| GET | `/tasks?projectId&status&priority&mine&assignee&open&dueBefore&topLevel&q` | trong các dự án nhìn thấy |
| GET / PUT / DELETE | `/tasks/{id}` | VIEWER / người làm (MANAGER hoặc MEMBER được giao/tạo) / MANAGER hoặc người tạo khi TODO |
| POST | `/tasks/{id}/transition` `{status}`, `/tasks/{id}/move` `{status, index}` | luật chuyển trạng thái; `TRANSITION_NOT_ALLOWED`, `TASK_BLOCKED`, `SUBTASKS_OPEN`, `PROJECT_CLOSED` 422 |
| PUT | `/tasks/{id}/assignees` | MANAGER hoặc người tạo |
| POST / PATCH / DELETE | `/tasks/{id}/checklist`, `/checklist/{itemId}` | người làm |
| POST / DELETE | `/tasks/{id}/dependencies`, `/dependencies/{dependsOnId}` | người làm; cùng dự án, `DEPENDENCY_CYCLE` 422 |
| GET / POST / PUT / DELETE | `/tasks/{id}/comments`, `/comments/{commentId}` | VIEWER (sửa: tác giả; xóa: tác giả hoặc MANAGER) |
| GET | `/tasks/{id}/activity` | VIEWER |

## Dashboard (bổ sung)
`hr` (nhân sự, đơn nghỉ chờ duyệt, đã chấm công hôm nay — theo quyền), `work` (việc của tôi đang mở/quá hạn, dự án đang chạy), `payrollAwaitingApproval` (chỉ với `payroll:approve`). Không có số liệu tiền lương.

---

# Phase 3 — Shopify & Commerce

"@cửa hàng" = quyền toàn công ty **hoặc** gán theo phạm vi STORE của cửa hàng đó.

## Stores — `/api/v1/stores`
| Method | Path | Quyền |
|---|---|---|
| GET | `/stores` | `store:read` (danh sách lọc theo phạm vi) |
| GET / PUT / DELETE | `/stores/{id}` | `store:read` / `store:update` @cửa hàng / `store:delete` (`STORE_CONNECTED` nếu chưa ngắt) |
| POST | `/stores` | `store:create` (cửa hàng chưa kết nối) |
| GET | `/stores/{id}/connection` | `store:read` @cửa hàng — không bao giờ trả token |
| POST | `/stores/{id}/sync` `{full}` | `store:update` @cửa hàng → 202 + job (`STORE_NOT_CONNECTED` 422) |
| POST | `/stores/{id}/disconnect` | `store:manage` @cửa hàng — thu hồi ở Shopify (best effort), xóa token |
| GET | `/stores/{id}/sync-jobs?status`, `/stores/{id}/webhook-events` | `store:read` @cửa hàng |
| POST | `/sync-jobs/{id}/retry` | `store:update` @cửa hàng (chỉ job FAILED/CANCELLED) |
| GET | `/sync/dashboard` | `store:read` — trạng thái, job 24h, lỗi gần đây, bán hàng 30 ngày theo cửa hàng |

## Shopify
| Method | Path | Mô tả |
|---|---|---|
| GET | `/shopify/status` | `{configured, apiVersion, scopes, webhooksEnabled, jobsEnabled}` (không lộ bí mật) |
| POST | `/shopify/oauth/start` `{shopDomain, storeId?, storeName?}` | `store:manage` → `{authorizeUrl, expiresAt}`; `INVALID_SHOP_DOMAIN` 400, `SHOP_ALREADY_CONNECTED` 409, `SHOPIFY_NOT_CONFIGURED` 503 |
| GET | `/shopify/oauth/callback?code&hmac&shop&state&timestamp` | Redirect URI (trình duyệt, cần phiên của người bắt đầu) → 302 `/shopify/stores/{id}?connected=1` hoặc `?error=OAUTH_STATE_INVALID|OAUTH_HMAC_INVALID|INVALID_SHOP_DOMAIN|OAUTH_EXPIRED|OAUTH_EXCHANGE_FAILED` |
| POST | `/shopify/webhooks` | Công khai, HMAC `X-Shopify-Hmac-Sha256` trên raw body (401 nếu sai), 200 cho mọi giao hợp lệ kể cả giao lặp (`X-Shopify-Webhook-Id`). Topic: `products/create|update|delete`, `orders/create|updated|cancelled|paid|fulfilled`, `customers/create|update`, `app/uninstalled`, `customers/data_request`, `customers/redact`, `shop/redact` |

## Products — `/api/v1/products`
| GET | `?q(tên/SKU)&status&storeId&page&size&sort=name|status|updatedAt` | `product:read` |
|---|---|---|
| GET | `/{id}` | `product:read` — biến thể + niêm yết từng cửa hàng (giá, tồn Shopify) |
| PUT | `/{id}` `{name, description, vendor, productType, status, version}` | `product:update` (dữ liệu nội bộ) |

## Customers — `/api/v1/customers`
| GET | `?q&status&source&storeId&page&size&sort` | `customer:read` |
|---|---|---|
| GET / POST / PUT / DELETE | `/{id}` | `customer:read/create/update/delete` (`CUSTOMER_EMAIL_TAKEN` 409; khách đồng bộ không xóa được; khách REDACTED không sửa được) |
| GET | `/export` | `customer:export` (CSV) |

## Orders — `/api/v1/orders` (chỉ đọc)
| GET | `?storeId&customerId&financialStatus&fulfillmentStatus&from&to&q&page&size&sort=placedAt|totalPrice|name` | `order:read` @cửa hàng (lọc theo phạm vi; `storeId` ngoài phạm vi → 403) |
|---|---|---|
| GET | `/{id}` | `order:read` @cửa hàng — dòng hàng + liên kết biến thể nội bộ |
| GET | `/export` | `order:export` (CSV) |

## Dashboard (bổ sung)
`sales30d`: theo cửa hàng — số đơn, doanh thu, hoàn tiền, AOV, tỷ lệ hoàn (không tính đơn hủy); chỉ với `order:read` toàn công ty.


# Phase 4 — Inventory & Procurement

Mã lỗi chung: `INVALID_STATUS` 422 (sai thứ tự trạng thái), `CONCURRENT_MODIFICATION` 409 (sai `version`), `INVALID_VARIANT` 400, `DUPLICATE_LINE` 400. Các yêu cầu ghi sổ / nhận hàng / giao hàng nhận `requestId` (≤ 50–100 ký tự): gửi lại cùng giá trị trả về kết quả lần đầu, không ghi sổ lần hai.

## Catalog — `/api/v1`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| GET | `/products?q&status&storeId&categoryId&brandId&page&size&sort` | `product:read` |
| POST | `/products` `{name, description, vendor, productType, status, categoryId, brandId, variants:[{sku, title, barcode, unit}]}` | `product:create` — `SKU_TAKEN` 409 (không phân biệt hoa thường), `INVALID_CATEGORY` / `INVALID_BRAND` 400 |
| PUT | `/products/{id}` `{…, categoryId, brandId, version}` | `product:update` |
| POST | `/products/{id}/variants`; PUT `/products/{id}/variants/{variantId}` `{sku, title, barcode, unit, version}` | `product:update` — SKU duy nhất |
| GET | `/product-variants/lookup?q` | `product:read` hoặc `inventory:read` (mọi phạm vi) hoặc `purchase_request:create` — tối đa 20, tìm SKU / tên / mã vạch |
| GET / POST / PUT / DELETE | `/product-categories[/{id}]` `{name, parentId, version}` | `product:read/create/update/delete` — `CATEGORY_NAME_TAKEN` 409, `CATEGORY_CYCLE` 422, `CATEGORY_IN_USE` 422 |
| GET / POST / PUT / DELETE | `/product-brands[/{id}]` | tương tự — `BRAND_NAME_TAKEN`, `BRAND_IN_USE` |

## Warehouses & inventory — `/api/v1`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| GET | `/warehouses` | `warehouse:read` (lọc theo kho được giao) — kèm `canOperate`, `canManage` |
| POST / PUT / DELETE | `/warehouses[/{id}]` `{code, name, branchId, address, status, allowNegative, version}` | `warehouse:create` / `warehouse:update`@kho / `warehouse:delete` — `WAREHOUSE_CODE_TAKEN` 409, `WAREHOUSE_IN_USE` 422 |
| GET | `/inventory/balances?warehouseId&q&variantId&lowOnly&page&size&sort` | `inventory:read`@kho — tồn thực, đang giữ, khả dụng, giá vốn BQ, giá trị, mức tối thiểu, `low`, `shopifyQuantity` |
| GET | `/inventory/balances/export?warehouseId&lowOnly` | `inventory:export` (CSV) |
| PUT | `/inventory/reorder-points` `{warehouseId, variantId, reorderPoint|null}` | `warehouse:update`@kho |
| GET | `/inventory/valuation` | `inventory:read` — giá trị theo kho (tiền tệ gốc), số mặt hàng tồn thấp |
| GET | `/inventory/movements?warehouseId&variantId&type&from&to&page&size` | `inventory:read`@kho — mặc định 90 ngày gần nhất |
| GET | `/inventory/documents?warehouseId&type&status&page&size&sort`, `/inventory/documents/{id}` | `inventory:read`@kho — chi tiết kèm dòng + bút toán |
| POST | `/inventory/documents` `{type: RECEIPT|ISSUE|TRANSFER|ADJUSTMENT, warehouseId, targetWarehouseId, reason, requestId, lines:[{variantId, quantity, unitCost}]}` | `inventory:create`@kho (ADJUSTMENT: `inventory:approve`@kho; TRANSFER: cả 2 kho) — `INSUFFICIENT_STOCK` 422, `REASON_REQUIRED` 400, `INVALID_TARGET` 400, `WAREHOUSE_INACTIVE` 422 |
| POST | `/inventory/counts` `{warehouseId, reason, variantIds}` | `inventory:create`@kho — mở phiếu kiểm kê (chụp tồn sổ sách) |
| PUT | `/inventory/counts/{id}/lines` `{lines:[{variantId, counted, note}]}` | `inventory:create`@kho |
| POST | `/inventory/counts/{id}/post` · `/inventory/counts/{id}/cancel` | `inventory:approve`@kho · `inventory:create`@kho — `COUNT_CLOSED` 422 |

## Order fulfillment — `/api/v1/orders/{id}/fulfillment`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| GET | `` | `inventory:read` (mọi phạm vi) hoặc `order:read` — từng dòng: đặt / đã giao / đang giữ / còn lại; các lần giao |
| POST | `/reserve` `{warehouseId}` | `inventory:create`@kho — giữ phần chưa giao của mọi dòng đã liên kết; `NOTHING_TO_RESERVE`, `ORDER_CANCELLED`, `INSUFFICIENT_STOCK` 422 |
| POST | `/release` | `inventory:create`@kho của hàng giữ |
| POST | `/ship` `{warehouseId, requestId, trackingCompany, trackingNumber, lines:[{orderItemId, quantity}]?}` | `inventory:create`@kho — không có `lines` = giao toàn bộ phần còn lại; `OVER_FULFILLMENT`, `UNMAPPED_LINE`, `NOTHING_TO_SHIP` 422 |

## Suppliers — `/api/v1/suppliers`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| GET | `?q&status&page&size&sort` | `supplier:read` — kèm điểm đánh giá trung bình |
| POST / GET / PUT / DELETE | `[/{id}]` `{code, name, taxCode, email, phone, address, contactName, paymentTermsDays, currency, status, notes, version}` | `supplier:create/read/update/delete` — `SUPPLIER_CODE_TAKEN` 409, `SUPPLIER_IN_USE` 422 |
| PUT | `/{id}/products` `{variantId, supplierSku, unitPrice, currency, leadTimeDays, minOrderQty}` · DELETE `/{id}/products/{variantId}` | `supplier:update` — upsert bảng giá |
| POST | `/{id}/reviews` `{purchaseOrderId, qualityRating, deliveryRating, comment}` | `supplier:create` — `ORDER_NOT_RECEIVED` 422, `ALREADY_REVIEWED` 409 |
| GET | `/api/v1/supplier-offers?variantId` | `supplier:read` hoặc `purchase_order:create` — giá của mọi NCC cho một biến thể |

## Purchase requests — `/api/v1/purchase-requests`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| GET | `?status&q&mine&page&size&sort` | `purchase_request:read` (tất cả) hoặc `purchase_request:create` (chỉ của mình) |
| POST / PUT | `[/{id}]` `{departmentId, warehouseId, neededBy, reason, lines:[{variantId, quantity, estimatedUnitPrice, supplierId, note}], version}` | `purchase_request:create` (sửa: người đề nghị khi DRAFT, hoặc `purchase_request:manage`) |
| GET | `/{id}` | người đề nghị hoặc `purchase_request:read` — kèm `canEdit/canDecide/canOrder` |
| POST | `/{id}/submit` · `/{id}/cancel` | người đề nghị / `purchase_request:manage` |
| POST | `/{id}/approve` `{note}` · `/{id}/reject` `{note}` | `purchase_request:approve` — `SELF_APPROVAL_FORBIDDEN` 403, `NOTE_REQUIRED` 400 khi từ chối |
| POST | `/{id}/order` `{supplierId}` | `purchase_order:create` — tạo đơn mua DRAFT từ đề nghị đã duyệt (giá từ bảng giá NCC cùng tiền tệ, nếu không thì giá dự kiến) |

## Purchase orders — `/api/v1/purchase-orders`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| GET | `?supplierId&warehouseId&status&paymentStatus&q&page&size&sort` · `/export` | `purchase_order:read` · `purchase_order:export` (CSV) |
| POST / PUT | `[/{id}]` `{supplierId, warehouseId, currency, expectedDate, notes, lines:[{variantId, quantity, unitPrice}], version}` | `purchase_order:create` / `purchase_order:update` (chỉ DRAFT; đơn từ đề nghị giữ kho nhận — `WAREHOUSE_FIXED`) |
| GET | `/{id}` | `purchase_order:read` — dòng, lần nhận, thanh toán, `canReceive/canPay`, tiền tệ gốc |
| POST | `/{id}/place` | `purchase_order:update` — `PRICE_REQUIRED`, `SUPPLIER_INACTIVE` 422 |
| POST | `/{id}/cancel` `{reason}` | `purchase_order:update` — chỉ DRAFT/ORDERED chưa nhận, chưa trả; đề nghị gốc về APPROVED |
| POST | `/{id}/receipts` `{requestId, exchangeRate, lines:[{lineId, quantity}]?}` | `purchase_order:update` **và** `inventory:create`@kho nhận — `OVER_RECEIPT`, `EXCHANGE_RATE_REQUIRED`, `INVALID_EXCHANGE_RATE`, `NOTHING_TO_RECEIVE` |
| POST | `/{id}/payments` `{amount, paidOn, method: BANK_TRANSFER|CASH|CARD|OTHER, reference, note}` | `purchase_order:approve` — `OVERPAYMENT` 422; trả đủ + nhận đủ → COMPLETED |
| GET | `/api/v1/procurement/dashboard` | `purchase_order:read` hoặc `purchase_request:read` — đề nghị chờ duyệt, đơn theo trạng thái, công nợ theo tiền tệ, top NCC 12 tháng, đơn gần đây |


# Tự fulfill đơn cửa hàng (2026-12-02)

## Fulfillment board — `/api/v1/fulfillment`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| GET | `/board?stage&assigneeId&unassigned&overdue&flagged&storeId&q&page&size&sort=dueAt\|stageChangedAt` | `fulfillment:read` — mặc định các công đoạn đang mở, hạn gửi sớm nhất trước; mỗi thẻ có địa chỉ giao, ghi chú, dòng hàng + cá nhân hóa, người phụ trách, cờ |
| GET | `/counts` | `fulfillment:read` — số đơn theo công đoạn, trễ hạn, cần chú ý |
| GET | `/print?orderIds=a,b,…` | `fulfillment:read` — tối đa 200, giữ thứ tự yêu cầu (phiếu sản xuất / đóng gói) |
| PUT | `/orders/{orderId}` `{stage, assigneeUserId, internalNote, version}` | `fulfillment:update` — `INVALID_STAGE` (SHIPPED chỉ qua ghi nhận gửi hàng), `STAGE_CLOSED`, `INVALID_ASSIGNEE`, `CONCURRENT_MODIFICATION` |
| POST | `/orders/{orderId}/acknowledge` | `fulfillment:update` — xóa cờ "sửa / hủy sau khi đã bắt đầu" |
| POST | `/bulk` `{orderIds, stage?, assign, assigneeUserId?}` | `fulfillment:update` — tất cả hoặc không, ≤ 200 đơn |

## Gửi hàng (bổ sung) — `/api/v1/orders/{id}/fulfillment`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| POST | `/ship` `{warehouseId?, requestId, trackingCompany, trackingNumber, trackingUrl, notifyCustomer, lines?}` | không có `warehouseId`: `fulfillment:update`, không trừ kho, cho phép dòng chưa liên kết sản phẩm ERP; có: như Phase 4. Đơn cửa hàng → `storeStatus` PENDING và job FULFILL |
| POST | `/{fulfillmentId}/retry-store` | `fulfillment:update` — chỉ khi `storeStatus` = FAILED (`NOT_RETRYABLE`) |

Đơn (`GET /api/v1/orders/{id}`) bổ sung `note`, `shipping {name, company, phone, address1, address2, city, province, zip, country, countryCode}`, `shippingMethod`, `items[].attributes [{key, value}]`, `work {stage, dueAt, assigneeUserId, flag}`. Kết nối cửa hàng (`GET /stores/{id}/connection`) bổ sung `missingScopes`. Cửa hàng bổ sung `handlingDays` (0–60).

# Quy trình vận hành — `/api/v1/workflow`
| Method | Path | Quyền / ghi chú |
|---|---|---|
| GET · PUT | `/team` · `/team/{userId}` | `workflow:read` · `workflow:manage` |
| GET · POST · PUT | `/products[/{id}]` | đọc · `workflow:manage` |
| PUT | `/products/{id}/c2/{1–13}` `{status, note}` | `workflow:update` + trong đội; mục 9, 13 cần quyền duyệt |
| POST | `/products/{id}/questions`, `/questions/{id}/answer` | trong đội |
| POST | `/products/{id}/c2/submit` · `approve` · `reopen {reason}` | trong đội · người duyệt khác người gửi · người duyệt |
| PUT | `/products/{id}/c3/{M1…X2}` `{status, evidenceForm, evidence, note}` | phòng phụ trách hoặc người duyệt; X2 chỉ người duyệt |
| POST | `/products/{id}/c3/submit` · `approve-web` · `approve-ads` | trong đội · người duyệt khác người gửi |
| POST | `/products/{id}/launch` `{decision, reason, reviewDate}` | giám đốc (người duyệt nếu đội không có giám đốc) |
| GET | `/overview` | `workflow:read` |
| GET | `/handoffs?history&mine&taskId` | `workflow:read` |
| POST | `/tasks/{id}/handoffs` · `/handoffs/{id}/withdraw` | người làm / người gửi hoặc `workflow:manage` |
| POST | `/handoffs/{id}/receipt` `{accept, passedChecks, issues, comments}` | đúng người nhận |
| GET · POST | `/issues?closed&taskId&mine` · `/issues` | đọc · trong đội |
| POST | `/issues/{id}/start` · `repaired` · `recheck` · `escalate` · `wont-fix` | người sửa · người sửa · người khác · trong đội · người duyệt |
| PUT | `/issues/{id}/owner` `{ownerId, dueDate}` | `workflow:manage` |
| GET · POST · PUT | `/tasks[/{id}]` | đọc (`status, department, productId, personId, overdue, q`) · `workflow:manage` |
| POST | `/tasks/{id}/start` · `submit` | người làm |
| POST | `/tasks/{id}/block` · `unblock` · `cancel` | người làm hoặc `workflow:manage` · `workflow:manage` |
| POST | `/tasks/{id}/qc` · `decision` · `receive` | người QC được giao · người duyệt · thành viên khác người làm (chỉ khi chưa bàn giao cho phòng nào). Lỗi gửi trong `issues: [{errorCode, severity, description}]` |
| GET | `/queue?all`, `/qc-logs` | `workflow:read` |

# Thông báo — `/api/v1/notifications`
Chỉ hộp thư của chính người dùng trong công ty đang chọn; không cần quyền riêng.

| Method | Path | Ghi chú |
|---|---|---|
| GET | `/?unread&page&size` | mới nhất trước |
| GET | `/unread-count` | `{count}` |
| POST | `/{id}/read` | 204 |
| POST | `/read-all?upTo={seq}` | chỉ các tin tới `seq` đã thấy |

# Thay đổi sau bàn giao — `/api/v1/workflow`

| Method | Path | Ghi chú |
|---|---|---|
| GET | `/changes?productId` | `workflow:read` |
| GET | `/products/{id}/users?source=RND` | các phòng đang dùng dữ liệu, trừ phòng sở hữu |
| POST | `/products/{id}/changes` | phòng sở hữu hoặc `workflow:manage`; phải đủ mọi phòng ở trên |
| POST | `/changes/{id}/approve` · `/reject` | người có quyền duyệt, không phải người đề xuất |
| POST | `/changes/{id}/withdraw` | người đề xuất hoặc quản lý, khi chưa duyệt |

# KPI & SLA — `/api/v1/workflow/metrics`
Mọi lệnh trả lại cả bảng. Phần trăm là số thập phân (0.95). `version` = null khi chỉ số chưa ai sửa.

| Method | Path | Quyền |
|---|---|---|
| GET | `/` | `workflow:read`; quản lý và người có quyền duyệt thấy mọi người, người khác chỉ thấy số cả đội và của mình |
| PUT | `/{code}/target` | `workflow:manage`, khi chưa duyệt |
| PUT | `/{code}/status` | `workflow:manage`; duyệt hoặc mở lại chỉ tiêu đã duyệt: Giám đốc (GD, có quyền duyệt), sau ít nhất 2 tuần đủ số liệu |
| PUT | `/{code}/log` | `workflow:manage`; chỉ với chỉ số ERP không tự tính; trùng tuần và người → 409 `DUP_WEEK` |
| DELETE | `/logs/{id}` | `workflow:manage` |

# Nhập từ Excel — `/api/v1/workflow/import`
`multipart/form-data`, tối đa 5 MB; cần `workflow:manage`. File không được lưu lại.

| Method | Path | Ghi chú |
|---|---|---|
| POST | `/preview` | `file`, `people` (JSON: tên trong file → userId hoặc null). Trả kết quả từng dòng và `fingerprint`; không ghi gì |
| POST | `/` | thêm `fingerprint` của bản xem trước; kết quả đã khác thì 409 `IMPORT_CHANGED` |
