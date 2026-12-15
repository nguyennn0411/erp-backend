package com.company.erp.modules.sales.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.sales.domain.OrderWork;

public interface OrderWorkRepository extends JpaRepository<OrderWork, UUID> {

    Optional<OrderWork> findByOrderId(UUID orderId);

    List<OrderWork> findByCompanyIdAndOrderIdIn(UUID companyId, Collection<UUID> orderIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from OrderWork w where w.companyId = :companyId and w.orderId = :orderId")
    Optional<OrderWork> lock(@Param("companyId") UUID companyId, @Param("orderId") UUID orderId);

    /** Board: open stages by default; overdue = due before now and still open. Oldest due first. */
    @Query("""
            select w from OrderWork w where w.companyId = :companyId
              and (:stage is null or w.stage = :stage)
              and (:stage is not null or w.stage in :defaultStages)
              and (:assigneeId is null or w.assigneeUserId = :assigneeId)
              and (:unassigned = false or w.assigneeUserId is null)
              and (:overdue = false or w.dueAt < :now)
              and (:flagged = false or w.flag is not null)
              and exists (select 1 from SalesOrder o where o.id = w.orderId
                  and (:storeId is null or o.storeId = :storeId)
                  and (:q is null or lower(o.name) like lower(concat('%', cast(:q as string), '%'))
                       or lower(coalesce(o.shippingName, '')) like lower(concat('%', cast(:q as string), '%'))
                       or lower(coalesce(o.email, '')) like lower(concat('%', cast(:q as string), '%'))))
            """)
    Page<OrderWork> board(@Param("companyId") UUID companyId, @Param("stage") OrderWork.Stage stage,
            @Param("defaultStages") Collection<OrderWork.Stage> defaultStages, @Param("assigneeId") UUID assigneeId,
            @Param("unassigned") boolean unassigned, @Param("overdue") boolean overdue, @Param("now") Instant now,
            @Param("flagged") boolean flagged, @Param("storeId") UUID storeId, @Param("q") String q, Pageable pageable);

    @Query("select w.stage as stage, count(w) as count from OrderWork w where w.companyId = :companyId group by w.stage")
    List<StageCount> stageCounts(@Param("companyId") UUID companyId);

    @Query("""
            select count(w) from OrderWork w where w.companyId = :companyId and w.dueAt < :now
              and w.stage in (com.company.erp.modules.sales.domain.OrderWork.Stage.NEW,
                              com.company.erp.modules.sales.domain.OrderWork.Stage.IN_PRODUCTION,
                              com.company.erp.modules.sales.domain.OrderWork.Stage.READY_TO_SHIP,
                              com.company.erp.modules.sales.domain.OrderWork.Stage.ON_HOLD)
            """)
    long countOverdue(@Param("companyId") UUID companyId, @Param("now") Instant now);

    long countByCompanyIdAndFlagIsNotNull(UUID companyId);

    interface StageCount {
        OrderWork.Stage getStage();

        Long getCount();
    }
}
