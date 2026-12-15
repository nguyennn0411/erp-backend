package com.company.erp.modules.access.application;

import java.util.List;
import java.util.Set;

/**
 * System role templates provisioned into every new company. Permissions reference only resources that
 * exist in the current release; later phases extend templates together with their permission migrations
 * (existing companies receive the same additions through the migration, see V13__hr_projects_permissions.sql).
 * OWNER always receives the full catalog.
 *
 * <p>Roles meant for a part of the organisation (Department Manager, Project Manager) are designed to be
 * assigned with a DEPARTMENT / PROJECT scope; assigned company-wide they apply to the whole company.
 * Payroll permissions are deliberately not part of the HR role: salary data is a separate authority.
 */
final class RoleTemplates {

    record Template(String code, String name, String description, Set<String> permissions) {
    }

    private static final Set<String> BASE = Set.of("company:read", "dashboard:read", "department:read", "position:read");

    static final List<Template> TEMPLATES = List.of(
            new Template("CEO", "CEO / Giám đốc", "Điều hành công ty, xem toàn bộ báo cáo",
                    union(BASE, "company:update", "branch:manage", "member:read", "role:read", "audit:read", "audit:export",
                            "employee:read", "employee:export", "attendance:read", "leave:read", "leave:approve",
                            "payroll:read", "payroll:approve", "kpi:read", "project:read", "project:create",
                            "store:read", "product:read", "customer:read", "order:read", "order:export",
                            "warehouse:read", "inventory:read", "supplier:read", "purchase_request:read", "purchase_request:approve",
                            "purchase_order:read", "purchase_order:export", "fulfillment:read", "workflow:manage")),
            new Template("DEPARTMENT_MANAGER", "Trưởng phòng", "Quản lý phòng ban (gán theo phạm vi phòng ban)",
                    union(BASE, "branch:read", "member:read", "employee:read", "attendance:read", "leave:read",
                            "leave:approve", "kpi:manage", "project:create")),
            new Template("PROJECT_MANAGER", "Quản lý dự án", "Quản lý dự án và công việc",
                    union(BASE, "member:read", "project:create")),
            new Template("HR_MANAGER", "Trưởng nhân sự", "Quản lý nhân sự, chấm công, nghỉ phép, KPI (không gồm lương)",
                    union(BASE, "branch:read", "member:read", "member:create", "member:update", "role:read",
                            "department:manage", "position:manage", "employee:manage", "employee_private:read",
                            "employee_private:update", "attendance:manage", "leave:manage", "kpi:manage")),
            new Template("FINANCE_MANAGER", "Trưởng tài chính", "Quản lý tài chính, duyệt bảng lương",
                    union(BASE, "branch:read", "member:read", "employee:read", "payroll:read", "payroll:approve",
                            "payroll:export", "store:read", "order:read", "order:export", "warehouse:read",
                            "inventory:read", "inventory:export", "supplier:read", "purchase_request:read", "purchase_request:approve",
                            "purchase_order:read", "purchase_order:approve", "purchase_order:export")),
            new Template("ACCOUNTANT", "Kế toán", "Nghiệp vụ kế toán, lập bảng lương",
                    union(BASE, "employee:read", "payroll:read", "payroll:create", "payroll:update", "payroll:delete",
                            "payroll:export", "store:read", "order:read", "order:export", "inventory:read",
                            "supplier:read", "purchase_order:read", "purchase_order:approve", "purchase_order:export")),
            new Template("SALES_MANAGER", "Trưởng kinh doanh", "Quản lý kinh doanh, cửa hàng, đơn hàng, khách hàng (có thể gán theo cửa hàng)",
                    union(BASE, "branch:read", "member:read", "project:create", "store:read", "product:read",
                            "customer:manage", "order:read", "order:export", "inventory:read", "warehouse:read", "fulfillment:manage")),
            new Template("WAREHOUSE_MANAGER", "Quản lý kho", "Quản lý kho hàng, tồn kho, giao hàng (có thể gán theo kho)",
                    union(BASE, "branch:read", "store:read", "product:read", "product:create", "product:update", "order:read",
                            "warehouse:manage", "inventory:manage", "supplier:read", "purchase_request:create",
                            "purchase_order:read", "purchase_order:update", "fulfillment:manage")),
            new Template("FULFILLMENT_STAFF", "Nhân viên xử lý đơn", "Sản xuất, đóng gói và gửi đơn hàng",
                    union(BASE, "order:read", "product:read", "fulfillment:read", "fulfillment:update", "warehouse:read",
                            "inventory:read", "inventory:create")),
            new Template("OPERATIONS_MANAGER", "Quản lý vận hành", "Giao việc, điều phối sản phẩm từ R&D đến Ads, QC và duyệt",
                    union(BASE, "member:read", "workflow:manage", "product:read", "order:read", "fulfillment:read")),
            new Template("OPERATIONS_STAFF", "Nhân viên vận hành", "R&D, Content, Thiết kế, Web, Ads: làm việc được giao",
                    union(BASE, "product:read", "workflow:read", "workflow:update")),
            new Template("PURCHASER", "Nhân viên mua hàng", "Quản lý nhà cung cấp, đề nghị mua và đơn mua hàng (nhận hàng do kho thực hiện)",
                    union(BASE, "product:read", "product:create", "warehouse:read", "inventory:read", "supplier:manage",
                            "purchase_request:read", "purchase_request:create", "purchase_order:create", "purchase_order:read",
                            "purchase_order:update", "purchase_order:export")),
            new Template("EMPLOYEE", "Nhân viên", "Nhân viên công ty (tự phục vụ: hồ sơ, chấm công, nghỉ phép, phiếu lương)", BASE),
            new Template("AUDITOR", "Kiểm toán viên", "Chỉ đọc và kiểm tra nhật ký",
                    union(BASE, "branch:read", "member:read", "role:read", "audit:read", "audit:export", "employee:read",
                            "attendance:read", "leave:read", "kpi:read", "project:read", "store:read", "product:read",
                            "customer:read", "order:read", "warehouse:read", "inventory:read", "supplier:read",
                            "purchase_request:read", "purchase_order:read", "fulfillment:read", "workflow:read")),
            new Template("GUEST", "Khách", "Quyền xem tối thiểu", Set.of("company:read")));

    private RoleTemplates() {
    }

    private static Set<String> union(Set<String> base, String... extra) {
        var s = new java.util.HashSet<>(base);
        s.addAll(List.of(extra));
        return Set.copyOf(s);
    }
}
