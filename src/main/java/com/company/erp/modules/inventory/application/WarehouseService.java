package com.company.erp.modules.inventory.application;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.company.CompanyDirectory;
import com.company.erp.modules.inventory.domain.Warehouse;
import com.company.erp.modules.inventory.repository.InventoryBalanceRepository;
import com.company.erp.modules.inventory.repository.StockDocumentRepository;
import com.company.erp.modules.inventory.repository.WarehouseRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.ScopeTargetValidator;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.security.ScopedResourceDeletedEvent;

@Service
public class WarehouseService implements ScopeTargetValidator {

    public record WarehouseCommand(String code, String name, UUID branchId, String address, Warehouse.Status status,
            boolean allowNegative, Long version) {
    }

    public record WarehouseView(UUID id, String code, String name, UUID branchId, String address, String status,
            boolean allowNegative, boolean canOperate, boolean canManage, long version) {
    }

    /** Sentinel for "IN :ids" when the user has company-wide access (an empty IN list is not portable). */
    static final Set<UUID> ALL = Set.of(new UUID(0, 0));

    private final WarehouseRepository warehouses;
    private final InventoryBalanceRepository balances;
    private final StockDocumentRepository documents;
    private final CompanyDirectory companies;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final ApplicationEventPublisher events;

    public WarehouseService(WarehouseRepository warehouses, InventoryBalanceRepository balances, StockDocumentRepository documents,
            CompanyDirectory companies, AccessControl access, AuditPublisher audit, ApplicationEventPublisher events) {
        this.warehouses = warehouses;
        this.balances = balances;
        this.documents = documents;
        this.companies = companies;
        this.access = access;
        this.audit = audit;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<WarehouseView> list() {
        Set<UUID> ids = readable("warehouse:read");
        return warehouses.findByCompanyIdOrderByCodeAsc(access.requireCompanyId()).stream()
                .filter(w -> ids == null || ids.contains(w.getId())).map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public WarehouseView get(UUID id) {
        if (!access.has("warehouse:read", ScopeType.WAREHOUSE, id)) access.require("inventory:read", ScopeType.WAREHOUSE, id);
        return view(load(id));
    }

    @Transactional
    public WarehouseView create(WarehouseCommand c) {
        access.require("warehouse:create");
        UUID companyId = access.requireCompanyId();
        validate(companyId, c, new UUID(0, 0));
        Warehouse w = new Warehouse(companyId, c.code(), c.name());
        w.configure(c.code(), c.name(), c.branchId(), c.address(), c.status(), c.allowNegative());
        warehouses.saveAndFlush(w);
        audit.record("warehouse.created", "warehouse", w.getId(), "Created warehouse " + w.getCode(),
                Map.of("allowNegative", w.isAllowNegative()));
        return view(w);
    }

    @Transactional
    public WarehouseView update(UUID id, WarehouseCommand c) {
        access.require("warehouse:update", ScopeType.WAREHOUSE, id);
        Warehouse w = load(id);
        if (c.version() == null || c.version().longValue() != w.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The warehouse was modified by someone else. Reload and try again.");
        }
        validate(w.getCompanyId(), c, w.getId());
        boolean policyChanged = w.isAllowNegative() != c.allowNegative();
        w.configure(c.code(), c.name(), c.branchId(), c.address(), c.status(), c.allowNegative());
        warehouses.saveAndFlush(w);
        audit.record("warehouse.updated", "warehouse", w.getId(), "Updated warehouse " + w.getCode(),
                policyChanged ? Map.of("allowNegative", w.isAllowNegative()) : Map.of());
        return view(w);
    }

    @Transactional
    public void delete(UUID id) {
        access.require("warehouse:delete");
        Warehouse w = load(id);
        if (documents.existsByWarehouseIdOrTargetWarehouseId(w.getId(), w.getId())
                || balances.existsByWarehouseIdAndOnHandNot(w.getId(), 0)) {
            throw ErpException.unprocessable("WAREHOUSE_IN_USE", "The warehouse has stock history; deactivate it instead");
        }
        events.publishEvent(new ScopedResourceDeletedEvent(w.getCompanyId(), ScopeType.WAREHOUSE, w.getId()));
        warehouses.delete(w);
        audit.record("warehouse.deleted", "warehouse", w.getId(), "Deleted warehouse " + w.getCode(), Map.of());
    }

    // ---------------------------------------------------------------- ScopeTargetValidator

    @Override
    public ScopeType scopeType() {
        return ScopeType.WAREHOUSE;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean exists(UUID companyId, UUID scopeId) {
        return scopeId != null && warehouses.existsByIdAndCompanyId(scopeId, companyId);
    }

    // ---------------------------------------------------------------- helpers used by inventory services

    /** null = every warehouse of the company; otherwise the warehouses the user holds the permission for. */
    Set<UUID> readable(String permission) {
        if (access.has(permission)) return null;
        Set<UUID> ids = new HashSet<>(access.scopedResourceIds(permission, ScopeType.WAREHOUSE));
        if (ids.isEmpty()) throw new PermissionDeniedException(permission);
        return ids;
    }

    Warehouse load(UUID id) {
        return warehouses.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("warehouse"));
    }

    /** Loads an ACTIVE warehouse the user may operate with the given permission. */
    Warehouse operable(UUID id, String permission) {
        Warehouse w = load(id);
        access.require(permission, ScopeType.WAREHOUSE, w.getId());
        if (!w.isActive()) throw ErpException.unprocessable("WAREHOUSE_INACTIVE", "Warehouse " + w.getCode() + " is inactive");
        return w;
    }

    private void validate(UUID companyId, WarehouseCommand c, UUID self) {
        if (warehouses.codeTaken(companyId, c.code().trim(), self)) {
            throw ErpException.conflict("WAREHOUSE_CODE_TAKEN", "Warehouse code already exists in this company");
        }
        if (c.branchId() != null && !companies.branchExists(companyId, c.branchId())) {
            throw ErpException.badRequest("INVALID_BRANCH", "Unknown branch");
        }
    }

    private WarehouseView view(Warehouse w) {
        return new WarehouseView(w.getId(), w.getCode(), w.getName(), w.getBranchId(), w.getAddress(), w.getStatus().name(),
                w.isAllowNegative(), access.has("inventory:create", ScopeType.WAREHOUSE, w.getId()),
                access.has("warehouse:update", ScopeType.WAREHOUSE, w.getId()), w.getVersion() == null ? 0 : w.getVersion());
    }
}
