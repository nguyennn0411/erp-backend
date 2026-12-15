-- Self-fulfillment workflow for store orders: what to make and where to ship (personalisation, shipping
-- address, note), an ERP-owned processing stage per order, shipments that may skip stock (made-to-order),
-- and pushing shipments + tracking back to Shopify through the job queue.

-- ---------------------------------------------------------------- order data needed to fulfil
-- Shipping name / phone / address are protected customer data (cleared by customers/redact and shop/redact).
ALTER TABLE orders
    ADD COLUMN note             varchar(5000),
    ADD COLUMN shipping_name    varchar(255),
    ADD COLUMN shipping_phone   varchar(50),
    ADD COLUMN shipping_address jsonb,
    ADD COLUMN shipping_method  varchar(255);

-- Line item properties, e.g. [{"key":"Name","value":"Emma"},{"key":"Fabric","value":"Red plaid"}]
ALTER TABLE order_items
    ADD COLUMN custom_attributes jsonb NOT NULL DEFAULT '[]';

-- Target days from order to shipment, per store (due date on the fulfillment board).
ALTER TABLE stores
    ADD COLUMN handling_days integer NOT NULL DEFAULT 3 CHECK (handling_days BETWEEN 0 AND 60);

-- ---------------------------------------------------------------- processing stage (ERP-owned)
CREATE TABLE order_work (
    id               uuid PRIMARY KEY,
    company_id       uuid         NOT NULL,
    order_id         uuid         NOT NULL,
    stage            varchar(20)  NOT NULL
        CHECK (stage IN ('NEW', 'IN_PRODUCTION', 'READY_TO_SHIP', 'SHIPPED', 'ON_HOLD', 'CANCELLED')),
    assignee_user_id uuid         REFERENCES users (id) ON DELETE SET NULL,
    due_at           timestamptz,
    flag             varchar(30)  CHECK (flag IN ('CANCELLED_AFTER_START', 'CHANGED_AFTER_START')),
    internal_note    varchar(2000),
    items_signature  varchar(64),
    stage_changed_at timestamptz  NOT NULL,
    version          bigint       NOT NULL DEFAULT 0,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    CONSTRAINT ux_order_work_order UNIQUE (order_id),
    CONSTRAINT fk_order_work_order FOREIGN KEY (company_id, order_id) REFERENCES orders (company_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_order_work_board ON order_work (company_id, stage, due_at);

INSERT INTO order_work (id, company_id, order_id, stage, due_at, stage_changed_at, version, created_at, updated_at)
SELECT gen_random_uuid(), o.company_id, o.id,
       CASE WHEN o.cancelled_at IS NOT NULL THEN 'CANCELLED'
            WHEN o.fulfillment_status = 'FULFILLED' THEN 'SHIPPED'
            ELSE 'NEW' END,
       o.placed_at + make_interval(days => s.handling_days), now(), 0, now(), now()
FROM orders o JOIN stores s ON s.id = o.store_id;

-- ---------------------------------------------------------------- shipments
-- A shipment may be recorded without stock (no warehouse / document) for made-to-order goods.
ALTER TABLE fulfillments
    ALTER COLUMN warehouse_id DROP NOT NULL,
    ALTER COLUMN document_id DROP NOT NULL,
    ADD COLUMN tracking_url           varchar(500),
    ADD COLUMN notify_customer        boolean      NOT NULL DEFAULT true,
    ADD COLUMN shopify_status         varchar(20)  NOT NULL DEFAULT 'NOT_APPLICABLE'
        CHECK (shopify_status IN ('NOT_APPLICABLE', 'PENDING', 'SYNCED', 'FAILED')),
    ADD COLUMN shopify_fulfillment_id varchar(255),
    ADD COLUMN shopify_error          varchar(500),
    ADD COLUMN request_id             varchar(100),
    ADD CONSTRAINT ux_fulfillments_request UNIQUE (company_id, request_id);
ALTER TABLE fulfillment_lines ALTER COLUMN variant_id DROP NOT NULL;

-- ---------------------------------------------------------------- job queue: push a shipment to the store
ALTER TABLE sync_jobs DROP CONSTRAINT sync_jobs_type_check;
ALTER TABLE sync_jobs
    ADD CONSTRAINT sync_jobs_type_check CHECK (type IN ('FULL_SYNC', 'INCREMENTAL_SYNC', 'REGISTER_WEBHOOKS', 'WEBHOOK', 'FULFILL')),
    ADD COLUMN reference_id uuid;

-- ---------------------------------------------------------------- permissions & role
INSERT INTO permissions (code, module, resource, action, description) VALUES
    ('fulfillment:read',   'sales', 'fulfillment', 'read',   'Xem bảng xử lý đơn, phiếu sản xuất / đóng gói'),
    ('fulfillment:update', 'sales', 'fulfillment', 'update', 'Chuyển công đoạn, giao việc, ghi nhận gửi hàng'),
    ('fulfillment:manage', 'sales', 'fulfillment', 'manage', 'Toàn quyền xử lý đơn');

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, p.code FROM roles r CROSS JOIN permissions p
WHERE r.code = 'OWNER' AND r.system_role
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, g.permission FROM roles r
JOIN (VALUES
    ('CEO', 'fulfillment:read'), ('SALES_MANAGER', 'fulfillment:manage'), ('WAREHOUSE_MANAGER', 'fulfillment:manage'),
    ('AUDITOR', 'fulfillment:read')
) AS g (role_code, permission) ON g.role_code = r.code
WHERE r.system_role
ON CONFLICT DO NOTHING;

INSERT INTO roles (id, company_id, code, name, description, system_role, version, created_at, updated_at)
SELECT gen_random_uuid(), c.id, 'FULFILLMENT_STAFF', 'Nhân viên xử lý đơn', 'Sản xuất, đóng gói và gửi đơn hàng',
       true, 0, now(), now()
FROM companies c
WHERE NOT EXISTS (SELECT 1 FROM roles r WHERE r.company_id = c.id AND r.code = 'FULFILLMENT_STAFF');

INSERT INTO role_permissions (role_id, permission_code)
SELECT r.id, p.permission FROM roles r
JOIN (VALUES ('company:read'), ('dashboard:read'), ('department:read'), ('position:read'), ('order:read'), ('product:read'),
             ('fulfillment:read'), ('fulfillment:update'), ('warehouse:read'), ('inventory:read'), ('inventory:create'))
    AS p (permission) ON true
WHERE r.code = 'FULFILLMENT_STAFF' AND r.system_role
ON CONFLICT DO NOTHING;
