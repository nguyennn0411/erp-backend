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
