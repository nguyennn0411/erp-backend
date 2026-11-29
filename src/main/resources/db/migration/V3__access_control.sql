-- Access module: permission catalog, company roles, memberships and scoped role assignments.

CREATE TABLE permissions (
    code        varchar(100) PRIMARY KEY,
    module      varchar(50)  NOT NULL,
    resource    varchar(50)  NOT NULL,
    action      varchar(20)  NOT NULL CHECK (action IN ('read', 'create', 'update', 'delete', 'approve', 'export', 'manage')),
    description varchar(255),
    CONSTRAINT ck_permissions_code CHECK (code = resource || ':' || action)
);

CREATE TABLE roles (
    id          uuid PRIMARY KEY,
    company_id  uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    code        varchar(50)  NOT NULL,
    name        varchar(100) NOT NULL,
    description varchar(500),
    system_role boolean      NOT NULL DEFAULT false,
    version     bigint       NOT NULL DEFAULT 0,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL
);

CREATE UNIQUE INDEX ux_roles_company_code ON roles (company_id, lower(code));

CREATE TABLE role_permissions (
    role_id         uuid         NOT NULL REFERENCES roles (id) ON DELETE CASCADE,
    permission_code varchar(100) NOT NULL REFERENCES permissions (code),
    PRIMARY KEY (role_id, permission_code)
);

CREATE TABLE company_memberships (
    id         uuid PRIMARY KEY,
    company_id uuid        NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status     varchar(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    job_title  varchar(150),
    joined_at  timestamptz NOT NULL,
    version    bigint      NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ux_memberships_company_user UNIQUE (company_id, user_id)
);

CREATE INDEX ix_memberships_user ON company_memberships (user_id);

CREATE TABLE role_assignments (
    id            uuid PRIMARY KEY,
    membership_id uuid        NOT NULL REFERENCES company_memberships (id) ON DELETE CASCADE,
    role_id       uuid        NOT NULL REFERENCES roles (id) ON DELETE RESTRICT,
    scope_type    varchar(20) NOT NULL CHECK (scope_type IN ('COMPANY', 'BRANCH', 'DEPARTMENT', 'STORE', 'WAREHOUSE', 'PROJECT')),
    scope_id      uuid,
    created_at    timestamptz NOT NULL,
    created_by    uuid,
    CONSTRAINT ck_role_assignment_scope CHECK ((scope_type = 'COMPANY') = (scope_id IS NULL))
);

CREATE UNIQUE INDEX ux_role_assignments ON role_assignments (membership_id, role_id, scope_type,
    coalesce(scope_id, '00000000-0000-0000-0000-000000000000'::uuid));
CREATE INDEX ix_role_assignments_role ON role_assignments (role_id);
CREATE INDEX ix_role_assignments_scope ON role_assignments (scope_type, scope_id) WHERE scope_id IS NOT NULL;

-- Defence in depth: a role assignment must reference a role of the membership's own company.
CREATE FUNCTION check_role_assignment_tenant() RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM company_memberships m JOIN roles r ON r.company_id = m.company_id
        WHERE m.id = NEW.membership_id AND r.id = NEW.role_id) THEN
        RAISE EXCEPTION 'role % does not belong to the company of membership %', NEW.role_id, NEW.membership_id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_role_assignment_tenant BEFORE INSERT OR UPDATE ON role_assignments
    FOR EACH ROW EXECUTE FUNCTION check_role_assignment_tenant();

-- Permission catalog for Phase 1 resources. Later phases add their permissions in their own migrations.
INSERT INTO permissions (code, module, resource, action, description) VALUES
    ('company:read',    'company',   'company',   'read',   'Xem hồ sơ và cấu hình công ty'),
    ('company:update',  'company',   'company',   'update', 'Cập nhật hồ sơ công ty'),
    ('company:manage',  'company',   'company',   'manage', 'Quản trị toàn bộ cấu hình công ty (bao gồm chính sách bảo mật)'),
    ('branch:read',     'company',   'branch',    'read',   'Xem chi nhánh'),
    ('branch:create',   'company',   'branch',    'create', 'Tạo chi nhánh'),
    ('branch:update',   'company',   'branch',    'update', 'Cập nhật chi nhánh'),
    ('branch:delete',   'company',   'branch',    'delete', 'Xóa chi nhánh'),
    ('branch:manage',   'company',   'branch',    'manage', 'Toàn quyền chi nhánh'),
    ('member:read',     'access',    'member',    'read',   'Xem thành viên công ty'),
    ('member:create',   'access',    'member',    'create', 'Thêm thành viên'),
    ('member:update',   'access',    'member',    'update', 'Cập nhật thành viên và gán vai trò'),
    ('member:delete',   'access',    'member',    'delete', 'Xóa thành viên khỏi công ty'),
    ('member:manage',   'access',    'member',    'manage', 'Toàn quyền thành viên'),
    ('role:read',       'access',    'role',      'read',   'Xem vai trò và quyền'),
    ('role:create',     'access',    'role',      'create', 'Tạo vai trò'),
    ('role:update',     'access',    'role',      'update', 'Cập nhật vai trò'),
    ('role:delete',     'access',    'role',      'delete', 'Xóa vai trò'),
    ('role:manage',     'access',    'role',      'manage', 'Toàn quyền vai trò'),
    ('audit:read',      'audit',     'audit',     'read',   'Xem nhật ký hoạt động'),
    ('audit:export',    'audit',     'audit',     'export', 'Xuất nhật ký hoạt động'),
    ('dashboard:read',  'analytics', 'dashboard', 'read',   'Xem dashboard công ty');
