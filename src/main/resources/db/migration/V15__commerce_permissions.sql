-- Phase 3 permissions and system-role grants for EXISTING companies (new companies: RoleTemplates).

INSERT INTO permissions (code, module, resource, action, description) VALUES
    ('store:read',      'stores',    'store',    'read',   'Xem cửa hàng, trạng thái kết nối và đồng bộ'),
    ('store:create',    'stores',    'store',    'create', 'Tạo cửa hàng'),
    ('store:update',    'stores',    'store',    'update', 'Cấu hình cửa hàng, đồng bộ thủ công, thử lại job lỗi'),
    ('store:delete',    'stores',    'store',    'delete', 'Xóa cửa hàng'),
    ('store:manage',    'stores',    'store',    'manage', 'Kết nối / ngắt kết nối Shopify và toàn quyền cửa hàng'),
    ('product:read',    'products',  'product',  'read',   'Xem danh mục sản phẩm'),
    ('product:create',  'products',  'product',  'create', 'Tạo sản phẩm nội bộ'),
    ('product:update',  'products',  'product',  'update', 'Sửa sản phẩm nội bộ'),
    ('product:delete',  'products',  'product',  'delete', 'Xóa sản phẩm nội bộ'),
    ('product:manage',  'products',  'product',  'manage', 'Toàn quyền sản phẩm'),
    ('customer:read',   'customers', 'customer', 'read',   'Xem khách hàng'),
    ('customer:create', 'customers', 'customer', 'create', 'Tạo khách hàng'),
    ('customer:update', 'customers', 'customer', 'update', 'Sửa khách hàng'),
    ('customer:delete', 'customers', 'customer', 'delete', 'Xóa khách hàng'),
    ('customer:export', 'customers', 'customer', 'export', 'Xuất danh sách khách hàng'),
    ('customer:manage', 'customers', 'customer', 'manage', 'Toàn quyền khách hàng'),
    ('order:read',      'sales',     'order',    'read',   'Xem đơn hàng'),
    ('order:export',    'sales',     'order',    'export', 'Xuất đơn hàng'),
    ('order:manage',    'sales',     'order',    'manage', 'Toàn quyền đơn hàng');

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, p.code FROM roles r CROSS JOIN permissions p
WHERE r.code = 'OWNER' AND r.system_role
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, g.permission FROM roles r
JOIN (VALUES
    ('CEO', 'store:read'), ('CEO', 'product:read'), ('CEO', 'customer:read'), ('CEO', 'order:read'), ('CEO', 'order:export'),
    ('SALES_MANAGER', 'store:read'), ('SALES_MANAGER', 'product:read'), ('SALES_MANAGER', 'customer:manage'),
    ('SALES_MANAGER', 'order:read'), ('SALES_MANAGER', 'order:export'),
    ('WAREHOUSE_MANAGER', 'store:read'), ('WAREHOUSE_MANAGER', 'product:read'), ('WAREHOUSE_MANAGER', 'order:read'),
    ('FINANCE_MANAGER', 'store:read'), ('FINANCE_MANAGER', 'order:read'), ('FINANCE_MANAGER', 'order:export'),
    ('ACCOUNTANT', 'store:read'), ('ACCOUNTANT', 'order:read'), ('ACCOUNTANT', 'order:export'),
    ('AUDITOR', 'store:read'), ('AUDITOR', 'product:read'), ('AUDITOR', 'customer:read'), ('AUDITOR', 'order:read')
) AS g (role_code, permission) ON g.role_code = r.code
WHERE r.system_role
ON CONFLICT DO NOTHING;
