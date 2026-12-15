package com.company.erp.modules.stores;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Public API of the stores module. Read methods are tenant-explicit (companyId parameter) because they
 * are also used by background jobs, which have no request context.
 */
public interface StoreDirectory {

    Optional<StoreInfo> find(UUID companyId, UUID storeId);

    Optional<StoreInfo> findByShopDomain(String shopDomain);

    Map<UUID, StoreInfo> findAll(UUID companyId, Collection<UUID> storeIds);

    List<StoreInfo> list(UUID companyId);

    /** Connected stores with scheduled sync enabled, across tenants. */
    List<StoreInfo> syncCandidates();

    /** Creates a new store (no permission check: caller is responsible), returns its id. */
    UUID create(UUID companyId, String name);

    void markConnected(UUID companyId, UUID storeId, String shopDomain, String currency, String timezone);

    void markDisconnected(UUID companyId, UUID storeId, boolean error, String reason);

    void syncFinished(UUID companyId, UUID storeId, Instant at, String error);

    /** Store ids (of the current request's company) the user can read for the permission: null = all. */
    Set<UUID> readableStoreIds(String permission);

    record StoreInfo(UUID id, UUID companyId, String code, String name, String shopDomain, String status,
            String connectionStatus, String currency, String timezone, boolean syncEnabled, int syncIntervalMinutes,
            Instant lastSyncedAt, int handlingDays) {
        public boolean connected() {
            return "CONNECTED".equals(connectionStatus);
        }
    }
}
