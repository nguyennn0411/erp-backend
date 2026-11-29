-- Company module: tenants (companies) and branches.

CREATE TABLE companies (
    id                      uuid PRIMARY KEY,
    code                    varchar(50)  NOT NULL,
    name                    varchar(200) NOT NULL,
    legal_name              varchar(255),
    tax_code                varchar(50),
    email                   varchar(320),
    phone                   varchar(50),
    website                 varchar(255),
    address                 varchar(500),
    base_currency           varchar(3)   NOT NULL DEFAULT 'VND',
    timezone                varchar(64)  NOT NULL DEFAULT 'Asia/Ho_Chi_Minh',
    default_locale          varchar(10)  NOT NULL DEFAULT 'vi',
    fiscal_year_start_month smallint     NOT NULL DEFAULT 1 CHECK (fiscal_year_start_month BETWEEN 1 AND 12),
    require_mfa             boolean      NOT NULL DEFAULT false,
    status                  varchar(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED', 'ARCHIVED')),
    created_by              uuid REFERENCES users (id) ON DELETE SET NULL,
    version                 bigint       NOT NULL DEFAULT 0,
    created_at              timestamptz  NOT NULL,
    updated_at              timestamptz  NOT NULL
);

CREATE UNIQUE INDEX ux_companies_code ON companies (lower(code));

CREATE TABLE branches (
    id         uuid PRIMARY KEY,
    company_id uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code       varchar(50)  NOT NULL,
    name       varchar(200) NOT NULL,
    address    varchar(500),
    phone      varchar(50),
    email      varchar(320),
    status     varchar(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    version    bigint       NOT NULL DEFAULT 0,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL
);

CREATE UNIQUE INDEX ux_branches_company_code ON branches (company_id, lower(code));
CREATE INDEX ix_branches_company_status ON branches (company_id, status);
