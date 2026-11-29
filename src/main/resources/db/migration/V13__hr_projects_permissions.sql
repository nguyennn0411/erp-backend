-- Phase 2 permission catalog and grants for the system roles of EXISTING companies.
-- New companies get the same grants from RoleTemplates (access module) at creation time.

INSERT INTO permissions (code, module, resource, action, description) VALUES
    ('department:read',         'organization', 'department',       'read',    'Xem phòng ban và sơ đồ tổ chức'),
    ('department:create',       'organization', 'department',       'create',  'Tạo phòng ban'),
    ('department:update',       'organization', 'department',       'update',  'Cập nhật phòng ban'),
    ('department:delete',       'organization', 'department',       'delete',  'Xóa phòng ban'),
    ('department:manage',       'organization', 'department',       'manage',  'Toàn quyền phòng ban'),
    ('position:read',           'organization', 'position',         'read',    'Xem chức danh'),
    ('position:create',         'organization', 'position',         'create',  'Tạo chức danh'),
    ('position:update',         'organization', 'position',         'update',  'Cập nhật chức danh'),
    ('position:delete',         'organization', 'position',         'delete',  'Xóa chức danh'),
    ('position:manage',         'organization', 'position',         'manage',  'Toàn quyền chức danh'),
    ('employee:read',           'employees',    'employee',         'read',    'Xem hồ sơ nhân viên (thông tin công việc)'),
    ('employee:create',         'employees',    'employee',         'create',  'Tạo hồ sơ nhân viên'),
    ('employee:update',         'employees',    'employee',         'update',  'Cập nhật hồ sơ nhân viên'),
    ('employee:delete',         'employees',    'employee',         'delete',  'Xóa hồ sơ nhân viên'),
    ('employee:export',         'employees',    'employee',         'export',  'Xuất danh sách nhân viên'),
    ('employee:manage',         'employees',    'employee',         'manage',  'Toàn quyền hồ sơ nhân viên'),
    ('employee_private:read',   'employees',    'employee_private', 'read',    'Xem thông tin cá nhân nhạy cảm (CCCD, tài khoản ngân hàng, địa chỉ)'),
    ('employee_private:update', 'employees',    'employee_private', 'update',  'Cập nhật thông tin cá nhân nhạy cảm'),
    ('attendance:read',         'attendance',   'attendance',       'read',    'Xem chấm công'),
    ('attendance:create',       'attendance',   'attendance',       'create',  'Chấm công thủ công'),
    ('attendance:update',       'attendance',   'attendance',       'update',  'Sửa chấm công'),
    ('attendance:delete',       'attendance',   'attendance',       'delete',  'Xóa chấm công'),
    ('attendance:manage',       'attendance',   'attendance',       'manage',  'Quản trị chấm công, lịch làm việc, ngày lễ'),
    ('leave:read',              'leave',        'leave',            'read',    'Xem đơn nghỉ phép'),
    ('leave:create',            'leave',        'leave',            'create',  'Tạo đơn nghỉ thay nhân viên'),
    ('leave:update',            'leave',        'leave',            'update',  'Hủy đơn nghỉ đang chờ của nhân viên'),
    ('leave:approve',           'leave',        'leave',            'approve', 'Duyệt / từ chối đơn nghỉ'),
    ('leave:manage',            'leave',        'leave',            'manage',  'Quản trị nghỉ phép và loại nghỉ'),
    ('payroll:read',            'payroll',      'payroll',          'read',    'Xem bảng lương và lương nhân viên'),
    ('payroll:create',          'payroll',      'payroll',          'create',  'Tạo kỳ lương'),
    ('payroll:update',          'payroll',      'payroll',          'update',  'Lập bảng lương, cập nhật lương nhân viên, gửi duyệt'),
    ('payroll:delete',          'payroll',      'payroll',          'delete',  'Xóa kỳ lương nháp'),
    ('payroll:approve',         'payroll',      'payroll',          'approve', 'Duyệt kỳ lương, đánh dấu đã chi trả'),
    ('payroll:export',          'payroll',      'payroll',          'export',  'Xuất bảng lương'),
    ('payroll:manage',          'payroll',      'payroll',          'manage',  'Toàn quyền lương (bao gồm chính sách thuế/bảo hiểm)'),
    ('kpi:read',                'kpi',          'kpi',              'read',    'Xem KPI'),
    ('kpi:create',              'kpi',          'kpi',              'create',  'Giao KPI'),
    ('kpi:update',              'kpi',          'kpi',              'update',  'Cập nhật KPI và tiến độ'),
    ('kpi:delete',              'kpi',          'kpi',              'delete',  'Xóa KPI'),
    ('kpi:manage',              'kpi',          'kpi',              'manage',  'Toàn quyền KPI'),
    ('project:read',            'projects',     'project',          'read',    'Xem mọi dự án (không cần là thành viên)'),
    ('project:create',          'projects',     'project',          'create',  'Tạo dự án'),
    ('project:update',          'projects',     'project',          'update',  'Quản lý mọi dự án như quản lý dự án'),
    ('project:delete',          'projects',     'project',          'delete',  'Xóa dự án'),
    ('project:manage',          'projects',     'project',          'manage',  'Toàn quyền dự án');

-- OWNER always holds the full catalog.
INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, p.code FROM roles r CROSS JOIN permissions p
WHERE r.code = 'OWNER' AND r.system_role
ON CONFLICT DO NOTHING;

-- Same grants as RoleTemplates for the other system roles.
INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, g.permission FROM roles r
JOIN (VALUES
    ('CEO', 'department:read'), ('CEO', 'position:read'), ('CEO', 'employee:read'), ('CEO', 'employee:export'),
    ('CEO', 'attendance:read'), ('CEO', 'leave:read'), ('CEO', 'leave:approve'), ('CEO', 'payroll:read'),
    ('CEO', 'payroll:approve'), ('CEO', 'kpi:read'), ('CEO', 'project:read'), ('CEO', 'project:create'),
    ('DEPARTMENT_MANAGER', 'department:read'), ('DEPARTMENT_MANAGER', 'position:read'), ('DEPARTMENT_MANAGER', 'employee:read'),
    ('DEPARTMENT_MANAGER', 'attendance:read'), ('DEPARTMENT_MANAGER', 'leave:read'), ('DEPARTMENT_MANAGER', 'leave:approve'),
    ('DEPARTMENT_MANAGER', 'kpi:manage'), ('DEPARTMENT_MANAGER', 'project:create'),
    ('PROJECT_MANAGER', 'department:read'), ('PROJECT_MANAGER', 'position:read'), ('PROJECT_MANAGER', 'project:create'),
    ('HR_MANAGER', 'department:read'), ('HR_MANAGER', 'position:read'), ('HR_MANAGER', 'department:manage'),
    ('HR_MANAGER', 'position:manage'), ('HR_MANAGER', 'employee:manage'), ('HR_MANAGER', 'employee_private:read'),
    ('HR_MANAGER', 'employee_private:update'), ('HR_MANAGER', 'attendance:manage'), ('HR_MANAGER', 'leave:manage'),
    ('HR_MANAGER', 'kpi:manage'),
    ('FINANCE_MANAGER', 'department:read'), ('FINANCE_MANAGER', 'position:read'), ('FINANCE_MANAGER', 'employee:read'),
    ('FINANCE_MANAGER', 'payroll:read'), ('FINANCE_MANAGER', 'payroll:approve'), ('FINANCE_MANAGER', 'payroll:export'),
    ('ACCOUNTANT', 'department:read'), ('ACCOUNTANT', 'position:read'), ('ACCOUNTANT', 'employee:read'),
    ('ACCOUNTANT', 'payroll:read'), ('ACCOUNTANT', 'payroll:create'), ('ACCOUNTANT', 'payroll:update'),
    ('ACCOUNTANT', 'payroll:delete'), ('ACCOUNTANT', 'payroll:export'),
    ('SALES_MANAGER', 'department:read'), ('SALES_MANAGER', 'position:read'), ('SALES_MANAGER', 'project:create'),
    ('WAREHOUSE_MANAGER', 'department:read'), ('WAREHOUSE_MANAGER', 'position:read'),
    ('EMPLOYEE', 'department:read'), ('EMPLOYEE', 'position:read'),
    ('AUDITOR', 'department:read'), ('AUDITOR', 'position:read'), ('AUDITOR', 'employee:read'), ('AUDITOR', 'attendance:read'),
    ('AUDITOR', 'leave:read'), ('AUDITOR', 'kpi:read'), ('AUDITOR', 'project:read')
) AS g (role_code, permission) ON g.role_code = r.code
WHERE r.system_role
ON CONFLICT DO NOTHING;
