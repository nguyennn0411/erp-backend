package com.company.erp.modules.stores.application;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.company.erp.modules.stores.StoreDirectory;
import com.company.erp.modules.stores.domain.Store;
import com.company.erp.modules.stores.repository.StoreRepository;
import com.company.erp.shared.auditing.AuditPublisher;
import com.company.erp.shared.exceptions.ErpException;
import com.company.erp.shared.security.AccessControl;
import com.company.erp.shared.security.PermissionDeniedException;
import com.company.erp.shared.security.ScopeTargetValidator;
import com.company.erp.shared.security.ScopeType;
import com.company.erp.shared.security.ScopedResourceDeletedEvent;

/**
 * Stores (sales channels). Read access is company-wide or STORE-scoped (e.g. a sales manager of one shop).
 * Connection state is written only by the shopify module through {@link StoreDirectory}.
 */
@Service
public class StoreService implements StoreDirectory, ScopeTargetValidator {

    public record StoreView(UUID id, String code, String name, String platform, String shopDomain, String status,
            String connectionStatus, String currency, String timezone, boolean syncEnabled, int syncIntervalMinutes,
            Instant lastSyncedAt, String lastError, int handlingDays, boolean canManage, long version, Instant createdAt) {
    }

    public record StoreCommand(String code, String name, Store.Status status, boolean syncEnabled, int syncIntervalMinutes,
            int handlingDays, Long version) {
    }

    private final StoreRepository stores;
    private final AccessControl access;
    private final AuditPublisher audit;
    private final ApplicationEventPublisher events;

    public StoreService(StoreRepository stores, AccessControl access, AuditPublisher audit, ApplicationEventPublisher events) {
        this.stores = stores;
        this.access = access;
        this.audit = audit;
        this.events = events;
    }

    // ---------------------------------------------------------------- management API

    @Transactional(readOnly = true)
    public List<StoreView> listVisible() {
        Set<UUID> ids = readableStoreIds("store:read");
        return stores.findByCompanyIdOrderByNameAsc(access.requireCompanyId()).stream()
                .filter(s -> ids == null || ids.contains(s.getId())).map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public StoreView get(UUID id) {
        access.require("store:read", ScopeType.STORE, id);
        return view(load(id));
    }

    @Transactional
    public StoreView create(StoreCommand cmd) {
        access.require("store:create");
        UUID companyId = access.requireCompanyId();
        if (stores.codeTaken(companyId, cmd.code().trim(), new UUID(0, 0))) {
            throw ErpException.conflict("STORE_CODE_TAKEN", "Store code already exists in this company");
        }
        Store s = new Store(companyId, cmd.code(), cmd.name());
        s.configure(cmd.code(), cmd.name(), cmd.status(), cmd.syncEnabled(), cmd.syncIntervalMinutes());
        s.setHandlingDays(cmd.handlingDays());
        stores.save(s);
        audit.record("store.created", "store", s.getId(), "Created store " + s.getName(), Map.of("code", s.getCode()));
        return view(s);
    }

    @Transactional
    public StoreView update(UUID id, StoreCommand cmd) {
        access.require("store:update", ScopeType.STORE, id);
        Store s = load(id);
        if (cmd.version() == null || cmd.version().longValue() != s.getVersion()) {
            throw ErpException.conflict("CONCURRENT_MODIFICATION", "The store was modified by someone else. Reload and try again.");
        }
        if (stores.codeTaken(s.getCompanyId(), cmd.code().trim(), s.getId())) {
            throw ErpException.conflict("STORE_CODE_TAKEN", "Store code already exists in this company");
        }
        s.configure(cmd.code(), cmd.name(), cmd.status(), cmd.syncEnabled(), cmd.syncIntervalMinutes());
        s.setHandlingDays(cmd.handlingDays());
        stores.saveAndFlush(s);
        audit.record("store.updated", "store", s.getId(), "Updated store " + s.getName(),
                Map.of("syncEnabled", s.isSyncEnabled(), "syncIntervalMinutes", s.getSyncIntervalMinutes()));
        return view(s);
    }

    @Transactional
    public void delete(UUID id) {
        access.require("store:delete");
        Store s = load(id);
        if (s.getConnectionStatus() == Store.ConnectionStatus.CONNECTED) {
            throw ErpException.unprocessable("STORE_CONNECTED", "Disconnect the store from Shopify before deleting it");
        }
        events.publishEvent(new ScopedResourceDeletedEvent(s.getCompanyId(), ScopeType.STORE, s.getId()));
        stores.delete(s);
        audit.record("store.deleted", "store", s.getId(), "Deleted store " + s.getName(), Map.of("code", s.getCode()));
    }

    // ---------------------------------------------------------------- StoreDirectory

    @Override
    public ScopeType scopeType() {
        return ScopeType.STORE;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean exists(UUID companyId, UUID scopeId) {
        return scopeId != null && stores.existsByIdAndCompanyId(scopeId, companyId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoreInfo> find(UUID companyId, UUID storeId) {
        return stores.findByIdAndCompanyId(storeId, companyId).map(StoreService::info);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoreInfo> findByShopDomain(String shopDomain) {
        return shopDomain == null ? Optional.empty() : stores.findByShopDomain(shopDomain.toLowerCase()).map(StoreService::info);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, StoreInfo> findAll(UUID companyId, Collection<UUID> storeIds) {
        if (storeIds == null || storeIds.isEmpty()) return Map.of();
        return stores.findByCompanyIdAndIdIn(companyId, storeIds).stream().collect(Collectors.toMap(Store::getId, StoreService::info));
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoreInfo> list(UUID companyId) {
        return stores.findByCompanyIdOrderByNameAsc(companyId).stream().map(StoreService::info).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoreInfo> syncCandidates() {
        return stores.syncCandidates().stream().map(StoreService::info).toList();
    }

    @Override
    @Transactional
    public UUID create(UUID companyId, String name) {
        String base = name.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        base = base.isEmpty() ? "STORE" : base.substring(0, Math.min(base.length(), 20));
        String code = base;
        for (int i = 2; stores.codeTaken(companyId, code, new UUID(0, 0)); i++) code = base + i;
        Store s = new Store(companyId, code, name);
        stores.save(s);
        return s.getId();
    }

    @Override
    @Transactional
    public void markConnected(UUID companyId, UUID storeId, String shopDomain, String currency, String timezone) {
        Store s = stores.findByIdAndCompanyId(storeId, companyId).orElseThrow(() -> ErpException.notFound("store"));
        s.connected(shopDomain.toLowerCase(), currency, timezone);
        stores.saveAndFlush(s);
    }

    @Override
    @Transactional
    public void markDisconnected(UUID companyId, UUID storeId, boolean error, String reason) {
        stores.findByIdAndCompanyId(storeId, companyId).ifPresent(s -> {
            s.disconnected(error ? Store.ConnectionStatus.ERROR : Store.ConnectionStatus.DISCONNECTED, reason);
            stores.saveAndFlush(s);
        });
    }

    @Override
    @Transactional
    public void syncFinished(UUID companyId, UUID storeId, Instant at, String error) {
        stores.findByIdAndCompanyId(storeId, companyId).ifPresent(s -> {
            s.syncFinished(at, error);
            stores.save(s);
        });
    }

    @Override
    public Set<UUID> readableStoreIds(String permission) {
        if (access.has(permission)) return null;
        Set<UUID> ids = new HashSet<>(access.scopedResourceIds(permission, ScopeType.STORE));
        if (ids.isEmpty()) throw new PermissionDeniedException(permission);
        return ids;
    }

    // ----------------------------------------------------------------

    private Store load(UUID id) {
        return stores.findByIdAndCompanyId(id, access.requireCompanyId()).orElseThrow(() -> ErpException.notFound("store"));
    }

    private StoreView view(Store s) {
        boolean manage = access.has("store:manage", ScopeType.STORE, s.getId());
        return new StoreView(s.getId(), s.getCode(), s.getName(), s.getPlatform(), s.getShopDomain(), s.getStatus().name(),
                s.getConnectionStatus().name(), s.getCurrency(), s.getTimezone(), s.isSyncEnabled(), s.getSyncIntervalMinutes(),
                s.getLastSyncedAt(), s.getLastError(), s.getHandlingDays(), manage, s.getVersion() == null ? 0 : s.getVersion(), s.getCreatedAt());
    }

    static StoreInfo info(Store s) {
        return new StoreInfo(s.getId(), s.getCompanyId(), s.getCode(), s.getName(), s.getShopDomain(), s.getStatus().name(),
                s.getConnectionStatus().name(), s.getCurrency(), s.getTimezone(), s.isSyncEnabled(), s.getSyncIntervalMinutes(),
                s.getLastSyncedAt(), s.getHandlingDays());
    }
}
