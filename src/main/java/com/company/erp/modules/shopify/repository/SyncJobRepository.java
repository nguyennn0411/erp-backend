package com.company.erp.modules.shopify.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.shopify.domain.SyncJob;

public interface SyncJobRepository extends JpaRepository<SyncJob, UUID> {

    Optional<SyncJob> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("""
            select j from SyncJob j where j.companyId = :companyId and j.storeId = :storeId
              and (:status is null or j.status = :status)
            """)
    Page<SyncJob> search(@Param("companyId") UUID companyId, @Param("storeId") UUID storeId,
            @Param("status") SyncJob.Status status, Pageable pageable);

    @Query("""
            select j from SyncJob j where j.storeId = :storeId and j.type = :type
              and j.status in (com.company.erp.modules.shopify.domain.SyncJob.Status.QUEUED,
                               com.company.erp.modules.shopify.domain.SyncJob.Status.RUNNING)
            """)
    Optional<SyncJob> findPending(@Param("storeId") UUID storeId, @Param("type") SyncJob.Type type);

    /** Claims due jobs; concurrent workers skip rows locked by others. Must run inside a transaction. */
    @Query(value = """
            select id from sync_jobs where status = 'QUEUED' and run_after <= :now
            order by run_after limit :limit for update skip locked
            """, nativeQuery = true)
    List<UUID> lockDue(@Param("now") Instant now, @Param("limit") int limit);

    @Modifying
    @Query(value = """
            update sync_jobs set status = 'RUNNING', attempts = attempts + 1, started_at = :now, locked_until = :lockedUntil,
                   updated_at = :now, version = version + 1
            where id = :id
            """, nativeQuery = true)
    int markRunning(@Param("id") UUID id, @Param("now") Instant now, @Param("lockedUntil") Instant lockedUntil);

    /** Jobs whose worker died (lock expired) go back to the queue. */
    @Modifying
    @Query(value = """
            update sync_jobs set status = 'QUEUED', locked_until = null, updated_at = :now, version = version + 1
            where status = 'RUNNING' and locked_until < :now
            """, nativeQuery = true)
    int requeueStale(@Param("now") Instant now);

    @Modifying
    @Query(value = """
            update sync_jobs set status = 'CANCELLED', finished_at = :now, last_error = :reason, updated_at = :now, version = version + 1
            where store_id = :storeId and status = 'QUEUED'
            """, nativeQuery = true)
    int cancelQueued(@Param("storeId") UUID storeId, @Param("now") Instant now, @Param("reason") String reason);

    interface StatusCount {
        UUID getStoreId();

        String getStatus();

        long getCount();
    }

    @Query(value = """
            select store_id as storeId, status, count(*) as count from sync_jobs
            where company_id = :companyId and created_at >= :since group by store_id, status
            """, nativeQuery = true)
    List<StatusCount> countsSince(@Param("companyId") UUID companyId, @Param("since") Instant since);

    @Query("""
            select j from SyncJob j where j.companyId = :companyId
              and j.status = com.company.erp.modules.shopify.domain.SyncJob.Status.FAILED
            order by j.updatedAt desc
            """)
    List<SyncJob> recentFailures(@Param("companyId") UUID companyId, Pageable pageable);
}
