-- Phase 3: stores, Shopify connections/OAuth/webhooks/sync jobs, product catalog with store listings,
-- customers with store links, orders.
--
-- Source of truth:
--   * Shopify owns the STORE-SIDE data: listing title/status/price/inventory per store, orders, the Shopify
--     customer profile and its order statistics. ERP never writes these back in Phase 3 (read-only sync).
--   * ERP owns the internal catalog (products / product_variants), the CRM customer record and all mappings.
--     Synced data is matched to existing ERP records (variant SKU, customer email) so a product or customer
--     present in several stores exists once in ERP.

CREATE TABLE stores (
    id                    uuid PRIMARY KEY,
    company_id            uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code                  varchar(50)  NOT NULL,
    name                  varchar(200) NOT NULL,
    platform              varchar(20)  NOT NULL DEFAULT 'SHOPIFY' CHECK (platform IN ('SHOPIFY')),
    shop_domain           varchar(255),
    status                varchar(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    connection_status     varchar(20)  NOT NULL DEFAULT 'NOT_CONNECTED'
        CHECK (connection_status IN ('NOT_CONNECTED', 'CONNECTED', 'DISCONNECTED', 'ERROR')),
    currency              varchar(3),
    timezone              varchar(64),
    sync_enabled          boolean      NOT NULL DEFAULT true,
    sync_interval_minutes integer      NOT NULL DEFAULT 15 CHECK (sync_interval_minutes BETWEEN 5 AND 1440),
    last_synced_at        timestamptz,
    last_error            varchar(1000),
    version               bigint       NOT NULL DEFAULT 0,
    created_at            timestamptz  NOT NULL,
    updated_at            timestamptz  NOT NULL,
    CONSTRAINT ux_stores_company_id UNIQUE (company_id, id),
    CONSTRAINT ck_stores_shop_domain CHECK (shop_domain IS NULL OR shop_domain ~ '^[a-z0-9][a-z0-9-]*\.myshopify\.com$')
);

CREATE UNIQUE INDEX ux_stores_company_code ON stores (company_id, lower(code));
-- One Shopify shop can be connected to one ERP store only (Shopify keeps one offline token per app and shop).
CREATE UNIQUE INDEX ux_stores_shop_domain ON stores (shop_domain) WHERE shop_domain IS NOT NULL;

CREATE TABLE shopify_connections (
    id                       uuid PRIMARY KEY,
    company_id               uuid          NOT NULL,
    store_id                 uuid          NOT NULL UNIQUE,
    shop_domain              varchar(255)  NOT NULL,
    scopes                   varchar(1000) NOT NULL,
    api_version              varchar(10)   NOT NULL,
    access_token_enc         varchar(1024),
    access_token_expires_at  timestamptz,
    refresh_token_enc        varchar(1024),
    refresh_token_expires_at timestamptz,
    shop_name                varchar(255),
    connected_by             uuid REFERENCES users (id) ON DELETE SET NULL,
    connected_at             timestamptz   NOT NULL,
    products_synced_at       timestamptz,
    customers_synced_at      timestamptz,
    orders_synced_at         timestamptz,
    version                  bigint        NOT NULL DEFAULT 0,
    created_at               timestamptz   NOT NULL,
    updated_at               timestamptz   NOT NULL,
    CONSTRAINT fk_connections_store FOREIGN KEY (company_id, store_id) REFERENCES stores (company_id, id) ON DELETE CASCADE
);

CREATE TABLE shopify_oauth_states (
    id          uuid PRIMARY KEY,
    state_hash  varchar(64)  NOT NULL UNIQUE,
    company_id  uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    user_id     uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    store_id    uuid,
    shop_domain varchar(255) NOT NULL,
    store_name  varchar(200),
    expires_at  timestamptz  NOT NULL,
    used_at     timestamptz,
    created_at  timestamptz  NOT NULL
);

-- Webhook deliveries. webhook_id (X-Shopify-Webhook-Id) is the idempotency key: a redelivery is acknowledged and ignored.
CREATE TABLE shopify_webhook_events (
    id           uuid PRIMARY KEY,
    webhook_id   varchar(100) NOT NULL UNIQUE,
    event_id     varchar(100),
    topic        varchar(100) NOT NULL,
    shop_domain  varchar(255) NOT NULL,
    company_id   uuid REFERENCES companies (id) ON DELETE CASCADE,
    store_id     uuid,
    api_version  varchar(20),
    resource_gid varchar(255),
    -- kept only until processed (compliance requests); cleared afterwards so customer PII is not retained
    payload      jsonb,
    triggered_at timestamptz,
    received_at  timestamptz  NOT NULL,
    processed_at timestamptz,
    status       varchar(20)  NOT NULL CHECK (status IN ('RECEIVED', 'PROCESSED', 'IGNORED', 'FAILED'))
);

CREATE INDEX ix_webhook_events_store ON shopify_webhook_events (store_id, received_at DESC);

CREATE TABLE sync_jobs (
    id               uuid PRIMARY KEY,
    company_id       uuid         NOT NULL,
    store_id         uuid         NOT NULL,
    type             varchar(30)  NOT NULL CHECK (type IN ('FULL_SYNC', 'INCREMENTAL_SYNC', 'REGISTER_WEBHOOKS', 'WEBHOOK')),
    status           varchar(20)  NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    trigger          varchar(20)  NOT NULL CHECK (trigger IN ('CONNECT', 'SCHEDULE', 'MANUAL', 'WEBHOOK', 'RETRY')),
    webhook_event_id uuid REFERENCES shopify_webhook_events (id) ON DELETE SET NULL,
    attempts         integer      NOT NULL DEFAULT 0,
    max_attempts     integer      NOT NULL DEFAULT 5,
    run_after        timestamptz  NOT NULL,
    locked_until     timestamptz,
    started_at       timestamptz,
    finished_at      timestamptz,
    last_error       varchar(2000),
    stats            jsonb        NOT NULL DEFAULT '{}'::jsonb,
    requested_by     uuid REFERENCES users (id) ON DELETE SET NULL,
    version          bigint       NOT NULL DEFAULT 0,
    created_at       timestamptz  NOT NULL,
    updated_at       timestamptz  NOT NULL,
    CONSTRAINT fk_sync_jobs_store FOREIGN KEY (company_id, store_id) REFERENCES stores (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_sync_jobs_due ON sync_jobs (run_after) WHERE status = 'QUEUED';
CREATE INDEX ix_sync_jobs_store ON sync_jobs (store_id, created_at DESC);
-- Idempotent enqueue: at most one pending full/incremental sync per store.
CREATE UNIQUE INDEX ux_sync_jobs_pending ON sync_jobs (store_id, type)
    WHERE status IN ('QUEUED', 'RUNNING') AND type IN ('FULL_SYNC', 'INCREMENTAL_SYNC', 'REGISTER_WEBHOOKS');

-- ---------------------------------------------------------------- products (internal catalog + store listings)

CREATE TABLE products (
    id           uuid PRIMARY KEY,
    company_id   uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    name         varchar(300)  NOT NULL,
    description  varchar(10000),
    vendor       varchar(255),
    product_type varchar(255),
    status       varchar(20)   NOT NULL CHECK (status IN ('ACTIVE', 'DRAFT', 'ARCHIVED')),
    source       varchar(20)   NOT NULL CHECK (source IN ('INTERNAL', 'SHOPIFY')),
    version      bigint        NOT NULL DEFAULT 0,
    created_at   timestamptz   NOT NULL,
    updated_at   timestamptz   NOT NULL,
    CONSTRAINT ux_products_company_id UNIQUE (company_id, id)
);

CREATE INDEX ix_products_name ON products (company_id, lower(name));

CREATE TABLE product_variants (
    id         uuid PRIMARY KEY,
    company_id uuid         NOT NULL,
    product_id uuid         NOT NULL,
    sku        varchar(255),
    title      varchar(300) NOT NULL,
    barcode    varchar(255),
    version    bigint       NOT NULL DEFAULT 0,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    CONSTRAINT ux_variants_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_variants_product FOREIGN KEY (company_id, product_id) REFERENCES products (company_id, id) ON DELETE CASCADE
);

-- SKU identifies a sellable item across stores (multi-store matching key).
CREATE UNIQUE INDEX ux_variants_company_sku ON product_variants (company_id, lower(sku)) WHERE sku IS NOT NULL AND sku <> '';
CREATE INDEX ix_variants_product ON product_variants (product_id);

CREATE TABLE store_product_listings (
    id                  uuid PRIMARY KEY,
    company_id          uuid         NOT NULL,
    store_id            uuid         NOT NULL,
    product_id          uuid         NOT NULL,
    external_id         varchar(255) NOT NULL,
    handle              varchar(255),
    title               varchar(300) NOT NULL,
    status              varchar(20)  NOT NULL,
    external_updated_at timestamptz,
    deleted_at          timestamptz,
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL,
    CONSTRAINT ux_listings_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_listings_store_external UNIQUE (store_id, external_id),
    CONSTRAINT fk_listings_store FOREIGN KEY (company_id, store_id) REFERENCES stores (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_listings_product FOREIGN KEY (company_id, product_id) REFERENCES products (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_listings_product ON store_product_listings (product_id);

CREATE TABLE store_variant_listings (
    id                  uuid PRIMARY KEY,
    company_id          uuid           NOT NULL,
    store_id            uuid           NOT NULL,
    listing_id          uuid           NOT NULL,
    variant_id          uuid           NOT NULL,
    external_id         varchar(255)   NOT NULL,
    sku                 varchar(255),
    title               varchar(300)   NOT NULL,
    price               numeric(19, 2) NOT NULL CHECK (price >= 0),
    currency            varchar(3),
    inventory_quantity  integer,
    external_updated_at timestamptz,
    deleted_at          timestamptz,
    created_at          timestamptz    NOT NULL,
    updated_at          timestamptz    NOT NULL,
    CONSTRAINT ux_variant_listings_store_external UNIQUE (store_id, external_id),
    CONSTRAINT fk_variant_listings_listing FOREIGN KEY (company_id, listing_id) REFERENCES store_product_listings (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_variant_listings_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_variant_listings_variant ON store_variant_listings (variant_id);

-- ---------------------------------------------------------------- customers

CREATE TABLE customers (
    id          uuid PRIMARY KEY,
    company_id  uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    full_name   varchar(300)  NOT NULL,
    email       varchar(320),
    phone       varchar(50),
    source      varchar(20)   NOT NULL CHECK (source IN ('INTERNAL', 'SHOPIFY')),
    status      varchar(20)   NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE', 'REDACTED')),
    notes       varchar(5000),
    version     bigint        NOT NULL DEFAULT 0,
    created_at  timestamptz   NOT NULL,
    updated_at  timestamptz   NOT NULL,
    CONSTRAINT ux_customers_company_id UNIQUE (company_id, id),
    CONSTRAINT ck_customers_email_lower CHECK (email IS NULL OR email = lower(email))
);

-- Email identifies a customer across stores (dedupe key).
CREATE UNIQUE INDEX ux_customers_company_email ON customers (company_id, email) WHERE email IS NOT NULL;
CREATE INDEX ix_customers_name ON customers (company_id, lower(full_name));

CREATE TABLE customer_store_links (
    id                  uuid PRIMARY KEY,
    company_id          uuid           NOT NULL,
    customer_id         uuid           NOT NULL,
    store_id            uuid           NOT NULL,
    external_id         varchar(255)   NOT NULL,
    orders_count        bigint         NOT NULL DEFAULT 0,
    amount_spent        numeric(19, 2) NOT NULL DEFAULT 0,
    currency            varchar(3),
    external_updated_at timestamptz,
    redacted_at         timestamptz,
    created_at          timestamptz    NOT NULL,
    updated_at          timestamptz    NOT NULL,
    CONSTRAINT ux_customer_links_store_external UNIQUE (store_id, external_id),
    CONSTRAINT fk_customer_links_customer FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_customer_links_store FOREIGN KEY (company_id, store_id) REFERENCES stores (company_id, id) ON DELETE CASCADE
);

CREATE INDEX ix_customer_links_customer ON customer_store_links (customer_id);

-- ---------------------------------------------------------------- orders

CREATE TABLE orders (
    id                  uuid PRIMARY KEY,
    company_id          uuid           NOT NULL,
    store_id            uuid           NOT NULL,
    external_id         varchar(255)   NOT NULL,
    name                varchar(100)   NOT NULL,
    customer_id         uuid,
    email               varchar(320),
    financial_status    varchar(40),
    fulfillment_status  varchar(40),
    currency            varchar(3)     NOT NULL,
    total_price         numeric(19, 2) NOT NULL,
    total_refunded      numeric(19, 2) NOT NULL DEFAULT 0,
    item_count          integer        NOT NULL DEFAULT 0,
    placed_at           timestamptz    NOT NULL,
    cancelled_at        timestamptz,
    closed_at           timestamptz,
    external_updated_at timestamptz,
    version             bigint         NOT NULL DEFAULT 0,
    created_at          timestamptz    NOT NULL,
    updated_at          timestamptz    NOT NULL,
    CONSTRAINT ux_orders_company_id UNIQUE (company_id, id),
    CONSTRAINT ux_orders_store_external UNIQUE (store_id, external_id),
    CONSTRAINT fk_orders_store FOREIGN KEY (company_id, store_id) REFERENCES stores (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_orders_customer FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id) ON DELETE SET NULL (customer_id)
);

CREATE INDEX ix_orders_company_placed ON orders (company_id, placed_at DESC);
CREATE INDEX ix_orders_customer ON orders (customer_id);

CREATE TABLE order_items (
    id                  uuid PRIMARY KEY,
    company_id          uuid           NOT NULL,
    order_id            uuid           NOT NULL,
    external_id         varchar(255)   NOT NULL,
    title               varchar(500)   NOT NULL,
    variant_title       varchar(300),
    sku                 varchar(255),
    quantity            integer        NOT NULL,
    current_quantity    integer        NOT NULL,
    unit_price          numeric(19, 2) NOT NULL,
    external_variant_id varchar(255),
    variant_id          uuid,
    CONSTRAINT fk_order_items_order FOREIGN KEY (company_id, order_id) REFERENCES orders (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_order_items_variant FOREIGN KEY (company_id, variant_id) REFERENCES product_variants (company_id, id) ON DELETE SET NULL (variant_id),
    CONSTRAINT ux_order_items_external UNIQUE (order_id, external_id)
);
