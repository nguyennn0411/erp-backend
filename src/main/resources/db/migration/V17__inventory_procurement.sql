-- Phase 4: catalog management, warehouses & inventory ledger, fulfillment, suppliers & procurement.
-- Tenant isolation: every child row references its parent through (company_id, id) composite keys.
-- Quantities are whole units (integer); money is numeric with an explicit currency column; inventory
-- values (unit / average cost) are in the company's base currency with 4 decimals.

-- ---------------------------------------------------------------- document numbering

CREATE TABLE document_sequences (
    company_id uuid        NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    kind       varchar(10) NOT NULL,
    year       integer     NOT NULL,
    next_value integer     NOT NULL,
    PRIMARY KEY (company_id, kind, year)
);

-- ---------------------------------------------------------------- catalog

CREATE TABLE product_categories (
    id         uuid PRIMARY KEY,
    company_id uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    name       varchar(150) NOT NULL,
    parent_id  uuid,
    version    bigint       NOT NULL DEFAULT 0,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    CONSTRAINT ux_product_categories_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_product_categories_parent FOREIGN KEY (company_id, parent_id)
        REFERENCES product_categories (company_id, id) ON DELETE SET NULL (parent_id),
    CONSTRAINT ck_product_categories_not_self CHECK (parent_id IS NULL OR parent_id <> id)
);
CREATE UNIQUE INDEX ux_product_categories_name ON product_categories (company_id, lower(name));

CREATE TABLE product_brands (
    id         uuid PRIMARY KEY,
    company_id uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    name       varchar(150) NOT NULL,
    version    bigint       NOT NULL DEFAULT 0,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    CONSTRAINT ux_product_brands_company_id UNIQUE (company_id, id)
);
CREATE UNIQUE INDEX ux_product_brands_name ON product_brands (company_id, lower(name));

ALTER TABLE products
    ADD COLUMN category_id uuid,
    ADD COLUMN brand_id    uuid,
    ADD CONSTRAINT fk_products_category FOREIGN KEY (company_id, category_id)
        REFERENCES product_categories (company_id, id) ON DELETE SET NULL (category_id),
    ADD CONSTRAINT fk_products_brand FOREIGN KEY (company_id, brand_id)
        REFERENCES product_brands (company_id, id) ON DELETE SET NULL (brand_id);

ALTER TABLE product_variants
    ADD COLUMN unit varchar(20) NOT NULL DEFAULT 'pcs';

-- ---------------------------------------------------------------- warehouses & inventory

CREATE TABLE warehouses (
    id             uuid PRIMARY KEY,
    company_id     uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code           varchar(30)  NOT NULL,
    name           varchar(200) NOT NULL,
    branch_id      uuid,
    address        varchar(500),
    status         varchar(20)  NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    allow_negative boolean      NOT NULL DEFAULT false,
    version        bigint       NOT NULL DEFAULT 0,
    created_at     timestamptz  NOT NULL,
    updated_at     timestamptz  NOT NULL,
    CONSTRAINT ux_warehouses_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_warehouses_code UNIQUE (company_id, code),
    CONSTRAINT fk_warehouses_branch FOREIGN KEY (company_id, branch_id)
        REFERENCES branches (company_id, id) ON DELETE SET NULL (branch_id)
);

-- One row per (warehouse, variant). Mutated only under a row lock (SELECT ... FOR UPDATE) together with
-- the stock_movements row that explains the change, in the same transaction.
CREATE TABLE inventory_balances (
    id            uuid PRIMARY KEY,
    company_id    uuid          NOT NULL,
    warehouse_id  uuid          NOT NULL,
    variant_id    uuid          NOT NULL,
    on_hand       integer       NOT NULL DEFAULT 0,
    reserved      integer       NOT NULL DEFAULT 0 CHECK (reserved >= 0),
    avg_cost      numeric(19, 4) NOT NULL DEFAULT 0 CHECK (avg_cost >= 0),
    reorder_point integer CHECK (reorder_point >= 0),
    version       bigint        NOT NULL DEFAULT 0,
    created_at    timestamptz   NOT NULL,
    updated_at    timestamptz   NOT NULL,
    CONSTRAINT ux_inventory_balances_wh_variant UNIQUE (warehouse_id, variant_id),
    CONSTRAINT fk_inventory_balances_wh FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_inventory_balances_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_inventory_balances_variant ON inventory_balances (company_id, variant_id);

CREATE TABLE stock_documents (
    id                  uuid PRIMARY KEY,
    company_id          uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    number              varchar(30)  NOT NULL,
    type                varchar(20)  NOT NULL CHECK (type IN ('RECEIPT', 'ISSUE', 'TRANSFER', 'ADJUSTMENT', 'COUNT')),
    status              varchar(20)  NOT NULL CHECK (status IN ('DRAFT', 'POSTED', 'CANCELLED')),
    warehouse_id        uuid         NOT NULL,
    target_warehouse_id uuid,
    reason              varchar(500),
    reference_type      varchar(30)  CHECK (reference_type IN ('PURCHASE_ORDER', 'FULFILLMENT')),
    reference_id        uuid,
    request_id          varchar(100),
    created_by          uuid         REFERENCES users (id) ON DELETE SET NULL,
    posted_by           uuid         REFERENCES users (id) ON DELETE SET NULL,
    posted_at           timestamptz,
    version             bigint       NOT NULL DEFAULT 0,
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL,
    CONSTRAINT ux_stock_documents_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_stock_documents_number UNIQUE (company_id, number),
    CONSTRAINT ux_stock_documents_request UNIQUE (company_id, request_id),
    CONSTRAINT fk_stock_documents_wh FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_stock_documents_target FOREIGN KEY (company_id, target_warehouse_id) REFERENCES warehouses (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_stock_documents_transfer CHECK ((type = 'TRANSFER') = (target_warehouse_id IS NOT NULL)
        AND (target_warehouse_id IS NULL OR target_warehouse_id <> warehouse_id))
);
CREATE INDEX ix_stock_documents_company_created ON stock_documents (company_id, created_at DESC);

CREATE TABLE stock_document_lines (
    id                uuid PRIMARY KEY,
    company_id        uuid          NOT NULL,
    document_id       uuid          NOT NULL,
    variant_id        uuid          NOT NULL,
    quantity          integer       NOT NULL,
    expected_quantity integer,
    unit_cost         numeric(19, 4) CHECK (unit_cost >= 0),
    note              varchar(500),
    CONSTRAINT fk_stock_document_lines_doc FOREIGN KEY (company_id, document_id) REFERENCES stock_documents (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_stock_document_lines_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id) ON DELETE CASCADE,
    CONSTRAINT ux_stock_document_lines_variant UNIQUE (document_id, variant_id)
);

-- Append-only ledger. idempotency_key makes every business event post at most once.
CREATE TABLE stock_movements (
    id              uuid PRIMARY KEY,
    company_id      uuid          NOT NULL,
    warehouse_id    uuid          NOT NULL,
    variant_id      uuid          NOT NULL,
    document_id     uuid,
    type            varchar(20)   NOT NULL CHECK (type IN ('RECEIPT', 'ISSUE', 'TRANSFER_OUT', 'TRANSFER_IN', 'ADJUSTMENT', 'SALE')),
    quantity        integer       NOT NULL CHECK (quantity <> 0),
    unit_cost       numeric(19, 4) NOT NULL CHECK (unit_cost >= 0),
    on_hand_after   integer       NOT NULL,
    avg_cost_after  numeric(19, 4) NOT NULL,
    idempotency_key varchar(150)  NOT NULL,
    created_by      uuid          REFERENCES users (id) ON DELETE SET NULL,
    occurred_at     timestamptz   NOT NULL,
    CONSTRAINT ux_stock_movements_key UNIQUE (company_id, idempotency_key),
    CONSTRAINT fk_stock_movements_wh FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_stock_movements_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_stock_movements_doc FOREIGN KEY (company_id, document_id) REFERENCES stock_documents (company_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_stock_movements_company_time ON stock_movements (company_id, occurred_at DESC);
CREATE INDEX ix_stock_movements_variant ON stock_movements (company_id, variant_id, occurred_at DESC);

CREATE FUNCTION stock_movements_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'stock_movements is append-only';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_stock_movements_immutable BEFORE UPDATE ON stock_movements
    FOR EACH ROW EXECUTE FUNCTION stock_movements_immutable();

-- ---------------------------------------------------------------- reservations & fulfillment

CREATE TABLE stock_reservations (
    id            uuid PRIMARY KEY,
    company_id    uuid        NOT NULL,
    warehouse_id  uuid        NOT NULL,
    variant_id    uuid        NOT NULL,
    order_id      uuid        NOT NULL,
    order_item_id uuid        NOT NULL REFERENCES order_items (id) ON DELETE CASCADE,
    quantity      integer     NOT NULL CHECK (quantity > 0),
    status        varchar(20) NOT NULL CHECK (status IN ('ACTIVE', 'RELEASED', 'CONSUMED')),
    created_by    uuid        REFERENCES users (id) ON DELETE SET NULL,
    version       bigint      NOT NULL DEFAULT 0,
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    CONSTRAINT fk_stock_reservations_wh FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_stock_reservations_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_stock_reservations_order FOREIGN KEY (company_id, order_id) REFERENCES orders (company_id, id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX ux_stock_reservations_active_item ON stock_reservations (order_item_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_stock_reservations_order ON stock_reservations (company_id, order_id);

CREATE TABLE fulfillments (
    id               uuid PRIMARY KEY,
    company_id       uuid         NOT NULL,
    order_id         uuid         NOT NULL,
    warehouse_id     uuid         NOT NULL,
    number           varchar(30)  NOT NULL,
    document_id      uuid         NOT NULL,
    tracking_company varchar(100),
    tracking_number  varchar(100),
    created_by       uuid         REFERENCES users (id) ON DELETE SET NULL,
    created_at       timestamptz  NOT NULL,
    CONSTRAINT ux_fulfillments_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_fulfillments_number UNIQUE (company_id, number),
    CONSTRAINT fk_fulfillments_order FOREIGN KEY (company_id, order_id) REFERENCES orders (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_fulfillments_wh FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_fulfillments_doc FOREIGN KEY (company_id, document_id) REFERENCES stock_documents (company_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_fulfillments_order ON fulfillments (company_id, order_id);

CREATE TABLE fulfillment_lines (
    id             uuid PRIMARY KEY,
    company_id     uuid    NOT NULL,
    fulfillment_id uuid    NOT NULL,
    order_item_id  uuid    NOT NULL REFERENCES order_items (id) ON DELETE CASCADE,
    variant_id     uuid    NOT NULL,
    quantity       integer NOT NULL CHECK (quantity > 0),
    CONSTRAINT fk_fulfillment_lines_f FOREIGN KEY (company_id, fulfillment_id) REFERENCES fulfillments (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_fulfillment_lines_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_fulfillment_lines_item ON fulfillment_lines (order_item_id);

-- ---------------------------------------------------------------- suppliers

CREATE TABLE suppliers (
    id                 uuid PRIMARY KEY,
    company_id         uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code               varchar(30)  NOT NULL,
    name               varchar(255) NOT NULL,
    tax_code           varchar(50),
    email              varchar(320),
    phone              varchar(50),
    address            varchar(500),
    contact_name       varchar(200),
    payment_terms_days integer      NOT NULL DEFAULT 0 CHECK (payment_terms_days BETWEEN 0 AND 365),
    currency           varchar(3)   NOT NULL,
    status             varchar(20)  NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    notes              varchar(2000),
    version            bigint       NOT NULL DEFAULT 0,
    created_at         timestamptz  NOT NULL,
    updated_at         timestamptz  NOT NULL,
    CONSTRAINT ux_suppliers_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_suppliers_code UNIQUE (company_id, code)
);

CREATE TABLE supplier_products (
    id             uuid PRIMARY KEY,
    company_id     uuid          NOT NULL,
    supplier_id    uuid          NOT NULL,
    variant_id     uuid          NOT NULL,
    supplier_sku   varchar(100),
    unit_price     numeric(19, 4) NOT NULL CHECK (unit_price >= 0),
    currency       varchar(3)    NOT NULL,
    lead_time_days integer       CHECK (lead_time_days BETWEEN 0 AND 365),
    min_order_qty  integer       NOT NULL DEFAULT 1 CHECK (min_order_qty > 0),
    version        bigint        NOT NULL DEFAULT 0,
    created_at     timestamptz   NOT NULL,
    updated_at     timestamptz   NOT NULL,
    CONSTRAINT ux_supplier_products UNIQUE (supplier_id, variant_id),
    CONSTRAINT fk_supplier_products_supplier FOREIGN KEY (company_id, supplier_id) REFERENCES suppliers (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_supplier_products_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_supplier_products_variant ON supplier_products (company_id, variant_id);

-- ---------------------------------------------------------------- purchase requests & orders

CREATE TABLE purchase_requests (
    id                uuid PRIMARY KEY,
    company_id        uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    number            varchar(30)   NOT NULL,
    requester_id      uuid          NOT NULL REFERENCES users (id),
    department_id     uuid,
    warehouse_id      uuid          NOT NULL,
    needed_by         date,
    reason            varchar(1000),
    status            varchar(20)   NOT NULL CHECK (status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'ORDERED', 'CANCELLED')),
    submitted_at      timestamptz,
    decided_by        uuid          REFERENCES users (id) ON DELETE SET NULL,
    decided_at        timestamptz,
    decision_note     varchar(1000),
    purchase_order_id uuid,
    version           bigint        NOT NULL DEFAULT 0,
    created_at        timestamptz   NOT NULL,
    updated_at        timestamptz   NOT NULL,
    CONSTRAINT ux_purchase_requests_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_purchase_requests_number UNIQUE (company_id, number),
    CONSTRAINT fk_purchase_requests_dept FOREIGN KEY (company_id, department_id) REFERENCES departments (company_id, id) ON DELETE SET NULL (department_id),
    CONSTRAINT fk_purchase_requests_wh FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id)
);
CREATE INDEX ix_purchase_requests_company_status ON purchase_requests (company_id, status, created_at DESC);

CREATE TABLE purchase_request_lines (
    id                   uuid PRIMARY KEY,
    company_id           uuid          NOT NULL,
    request_id           uuid          NOT NULL,
    variant_id           uuid          NOT NULL,
    quantity             integer       NOT NULL CHECK (quantity > 0),
    estimated_unit_price numeric(19, 4) CHECK (estimated_unit_price >= 0),
    supplier_id          uuid,
    note                 varchar(500),
    CONSTRAINT fk_pr_lines_request FOREIGN KEY (company_id, request_id) REFERENCES purchase_requests (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_pr_lines_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_pr_lines_supplier FOREIGN KEY (company_id, supplier_id) REFERENCES suppliers (company_id, id) ON DELETE SET NULL (supplier_id)
);

CREATE TABLE purchase_orders (
    id             uuid PRIMARY KEY,
    company_id     uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    number         varchar(30)   NOT NULL,
    supplier_id    uuid          NOT NULL,
    warehouse_id   uuid          NOT NULL,
    request_id     uuid,
    currency       varchar(3)    NOT NULL,
    status         varchar(20)   NOT NULL CHECK (status IN ('DRAFT', 'ORDERED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'COMPLETED', 'CANCELLED')),
    payment_status varchar(20)   NOT NULL CHECK (payment_status IN ('UNPAID', 'PARTIAL', 'PAID')),
    expected_date  date,
    notes          varchar(2000),
    total          numeric(19, 2) NOT NULL DEFAULT 0 CHECK (total >= 0),
    paid_amount    numeric(19, 2) NOT NULL DEFAULT 0 CHECK (paid_amount >= 0 AND paid_amount <= total),
    created_by     uuid          REFERENCES users (id) ON DELETE SET NULL,
    ordered_by     uuid          REFERENCES users (id) ON DELETE SET NULL,
    ordered_at     timestamptz,
    completed_at   timestamptz,
    version        bigint        NOT NULL DEFAULT 0,
    created_at     timestamptz   NOT NULL,
    updated_at     timestamptz   NOT NULL,
    CONSTRAINT ux_purchase_orders_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_purchase_orders_number UNIQUE (company_id, number),
    CONSTRAINT fk_purchase_orders_supplier FOREIGN KEY (company_id, supplier_id) REFERENCES suppliers (company_id, id),
    CONSTRAINT fk_purchase_orders_wh FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_purchase_orders_request FOREIGN KEY (company_id, request_id) REFERENCES purchase_requests (company_id, id) ON DELETE SET NULL (request_id)
);
CREATE INDEX ix_purchase_orders_company_status ON purchase_orders (company_id, status, created_at DESC);
CREATE INDEX ix_purchase_orders_supplier ON purchase_orders (company_id, supplier_id);
-- one live PO per approved request
CREATE UNIQUE INDEX ux_purchase_orders_request ON purchase_orders (request_id) WHERE request_id IS NOT NULL AND status <> 'CANCELLED';

ALTER TABLE purchase_requests ADD CONSTRAINT fk_purchase_requests_po FOREIGN KEY (company_id, purchase_order_id)
    REFERENCES purchase_orders (company_id, id) ON DELETE SET NULL (purchase_order_id);

CREATE TABLE purchase_order_lines (
    id                uuid PRIMARY KEY,
    company_id        uuid          NOT NULL,
    order_id          uuid          NOT NULL,
    variant_id        uuid          NOT NULL,
    quantity          integer       NOT NULL CHECK (quantity > 0),
    received_quantity integer       NOT NULL DEFAULT 0 CHECK (received_quantity >= 0),
    unit_price        numeric(19, 4) NOT NULL CHECK (unit_price >= 0),
    line_total        numeric(19, 2) NOT NULL CHECK (line_total >= 0),
    CONSTRAINT fk_po_lines_order FOREIGN KEY (company_id, order_id) REFERENCES purchase_orders (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_po_lines_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT ux_po_lines_variant UNIQUE (order_id, variant_id),
    CONSTRAINT ck_po_lines_received CHECK (received_quantity <= quantity)
);

CREATE TABLE purchase_receipts (
    id                uuid PRIMARY KEY,
    company_id        uuid          NOT NULL,
    order_id          uuid          NOT NULL,
    stock_document_id uuid          NOT NULL,
    exchange_rate     numeric(19, 8) NOT NULL CHECK (exchange_rate > 0),
    request_id        varchar(100)  NOT NULL,
    received_by       uuid          REFERENCES users (id) ON DELETE SET NULL,
    received_at       timestamptz   NOT NULL,
    CONSTRAINT fk_purchase_receipts_order FOREIGN KEY (company_id, order_id) REFERENCES purchase_orders (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_purchase_receipts_doc FOREIGN KEY (company_id, stock_document_id) REFERENCES stock_documents (company_id, id),
    CONSTRAINT ux_purchase_receipts_request UNIQUE (company_id, request_id)
);
CREATE INDEX ix_purchase_receipts_order ON purchase_receipts (order_id);

CREATE TABLE purchase_payments (
    id          uuid PRIMARY KEY,
    company_id  uuid          NOT NULL,
    order_id    uuid          NOT NULL,
    amount      numeric(19, 2) NOT NULL CHECK (amount > 0),
    paid_on     date          NOT NULL,
    method      varchar(30)   NOT NULL CHECK (method IN ('BANK_TRANSFER', 'CASH', 'CARD', 'OTHER')),
    reference   varchar(100),
    note        varchar(500),
    recorded_by uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at  timestamptz   NOT NULL,
    CONSTRAINT fk_purchase_payments_order FOREIGN KEY (company_id, order_id) REFERENCES purchase_orders (company_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_purchase_payments_order ON purchase_payments (order_id);

CREATE TABLE supplier_reviews (
    id                uuid PRIMARY KEY,
    company_id        uuid          NOT NULL,
    supplier_id       uuid          NOT NULL,
    purchase_order_id uuid,
    quality_rating    smallint      NOT NULL CHECK (quality_rating BETWEEN 1 AND 5),
    delivery_rating   smallint      NOT NULL CHECK (delivery_rating BETWEEN 1 AND 5),
    comment           varchar(2000),
    reviewer_id       uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at        timestamptz   NOT NULL,
    CONSTRAINT fk_supplier_reviews_supplier FOREIGN KEY (company_id, supplier_id) REFERENCES suppliers (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_supplier_reviews_po FOREIGN KEY (company_id, purchase_order_id) REFERENCES purchase_orders (company_id, id) ON DELETE SET NULL (purchase_order_id)
);
CREATE UNIQUE INDEX ux_supplier_reviews_po ON supplier_reviews (purchase_order_id) WHERE purchase_order_id IS NOT NULL;
CREATE INDEX ix_supplier_reviews_supplier ON supplier_reviews (company_id, supplier_id);
