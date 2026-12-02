-- Phase 4 permissions and system-role grants for EXISTING companies (new companies: RoleTemplates).
-- warehouse:* and inventory:* may also be granted at WAREHOUSE scope.

INSERT INTO permissions (code, module, resource, action, description) VALUES
    ('warehouse:read',          'inventory',   'warehouse',        'read',    'Xem kho hàng'),
    ('warehouse:create',        'inventory',   'warehouse',        'create',  'Tạo kho hàng'),
    ('warehouse:update',        'inventory',   'warehouse',        'update',  'Sửa kho hàng, chính sách tồn âm, mức tồn tối thiểu'),
    ('warehouse:delete',        'inventory',   'warehouse',        'delete',  'Xóa kho hàng chưa phát sinh'),
    ('warehouse:manage',        'inventory',   'warehouse',        'manage',  'Toàn quyền kho hàng'),
    ('inventory:read',          'inventory',   'inventory',        'read',    'Xem tồn kho, sổ kho, chứng từ kho'),
    ('inventory:create',        'inventory',   'inventory',        'create',  'Nhập / xuất / chuyển kho, giữ hàng và giao hàng'),
    ('inventory:approve',       'inventory',   'inventory',        'approve', 'Điều chỉnh tồn kho và chốt kiểm kê'),
    ('inventory:export',        'inventory',   'inventory',        'export',  'Xuất báo cáo tồn kho'),
    ('inventory:manage',        'inventory',   'inventory',        'manage',  'Toàn quyền tồn kho'),
    ('supplier:read',           'procurement', 'supplier',         'read',    'Xem nhà cung cấp'),
    ('supplier:create',         'procurement', 'supplier',         'create',  'Tạo nhà cung cấp, đánh giá nhà cung cấp'),
    ('supplier:update',         'procurement', 'supplier',         'update',  'Sửa nhà cung cấp và bảng giá'),
    ('supplier:delete',         'procurement', 'supplier',         'delete',  'Xóa nhà cung cấp chưa có đơn mua'),
    ('supplier:manage',         'procurement', 'supplier',         'manage',  'Toàn quyền nhà cung cấp'),
    ('purchase_request:read',   'procurement', 'purchase_request', 'read',    'Xem tất cả đề nghị mua hàng'),
    ('purchase_request:create', 'procurement', 'purchase_request', 'create',  'Lập đề nghị mua hàng'),
    ('purchase_request:approve','procurement', 'purchase_request', 'approve', 'Duyệt / từ chối đề nghị mua hàng'),
    ('purchase_request:manage', 'procurement', 'purchase_request', 'manage',  'Toàn quyền đề nghị mua hàng'),
    ('purchase_order:read',     'procurement', 'purchase_order',   'read',    'Xem đơn mua hàng'),
    ('purchase_order:create',   'procurement', 'purchase_order',   'create',  'Lập đơn mua hàng'),
    ('purchase_order:update',   'procurement', 'purchase_order',   'update',  'Sửa, phát hành, hủy đơn mua; nhận hàng'),
    ('purchase_order:approve',  'procurement', 'purchase_order',   'approve', 'Ghi nhận thanh toán cho nhà cung cấp'),
    ('purchase_order:export',   'procurement', 'purchase_order',   'export',  'Xuất đơn mua hàng'),
    ('purchase_order:manage',   'procurement', 'purchase_order',   'manage',  'Toàn quyền đơn mua hàng');

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, p.code FROM roles r CROSS JOIN permissions p
WHERE r.code = 'OWNER' AND r.system_role
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, g.permission FROM roles r
JOIN (VALUES
    ('CEO', 'warehouse:read'), ('CEO', 'inventory:read'), ('CEO', 'supplier:read'), ('CEO', 'purchase_request:read'),
    ('CEO', 'purchase_request:approve'), ('CEO', 'purchase_order:read'), ('CEO', 'purchase_order:export'),
    ('WAREHOUSE_MANAGER', 'product:create'), ('WAREHOUSE_MANAGER', 'product:update'),
    ('WAREHOUSE_MANAGER', 'warehouse:manage'), ('WAREHOUSE_MANAGER', 'inventory:manage'), ('WAREHOUSE_MANAGER', 'supplier:read'),
    ('WAREHOUSE_MANAGER', 'purchase_request:create'), ('WAREHOUSE_MANAGER', 'purchase_order:read'),
    ('WAREHOUSE_MANAGER', 'purchase_order:update'),
    ('FINANCE_MANAGER', 'warehouse:read'), ('FINANCE_MANAGER', 'inventory:read'), ('FINANCE_MANAGER', 'inventory:export'),
    ('FINANCE_MANAGER', 'supplier:read'), ('FINANCE_MANAGER', 'purchase_request:read'), ('FINANCE_MANAGER', 'purchase_request:approve'),
    ('FINANCE_MANAGER', 'purchase_order:read'), ('FINANCE_MANAGER', 'purchase_order:approve'), ('FINANCE_MANAGER', 'purchase_order:export'),
    ('ACCOUNTANT', 'inventory:read'), ('ACCOUNTANT', 'supplier:read'), ('ACCOUNTANT', 'purchase_order:read'),
    ('ACCOUNTANT', 'purchase_order:approve'), ('ACCOUNTANT', 'purchase_order:export'),
    ('SALES_MANAGER', 'inventory:read'), ('SALES_MANAGER', 'warehouse:read'),
    ('AUDITOR', 'warehouse:read'), ('AUDITOR', 'inventory:read'), ('AUDITOR', 'supplier:read'),
    ('AUDITOR', 'purchase_request:read'), ('AUDITOR', 'purchase_order:read')
) AS g (role_code, permission) ON g.role_code = r.code
WHERE r.system_role
ON CONFLICT DO NOTHING;

-- Procurement officer: new system role for existing companies (new companies get it from RoleTemplates).
INSERT INTO roles (id, company_id, code, name, description, system_role, version, created_at, updated_at)
SELECT gen_random_uuid(), c.id, 'PURCHASER', 'Nhân viên mua hàng', 'Quản lý nhà cung cấp, đề nghị mua và đơn mua hàng (nhận hàng do kho thực hiện)',
       true, 0, now(), now()
FROM companies c
WHERE NOT EXISTS (SELECT 1 FROM roles r WHERE r.company_id = c.id AND r.code = 'PURCHASER');

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, p.permission FROM roles r
JOIN (VALUES ('company:read'), ('dashboard:read'), ('department:read'), ('position:read'), ('product:read'),
             ('product:create'), ('warehouse:read'), ('inventory:read'), ('supplier:manage'), ('purchase_request:read'),
             ('purchase_request:create'), ('purchase_order:create'), ('purchase_order:read'), ('purchase_order:update'),
             ('purchase_order:export')) AS p (permission) ON true
WHERE r.code = 'PURCHASER' AND r.system_role
ON CONFLICT DO NOTHING;
