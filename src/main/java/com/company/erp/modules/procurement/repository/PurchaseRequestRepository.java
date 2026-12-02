package com.company.erp.modules.procurement.repository;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.procurement.domain.PurchaseRequest;

public interface PurchaseRequestRepository extends JpaRepository<PurchaseRequest, UUID> {

    Optional<PurchaseRequest> findByIdAndCompanyId(UUID id, UUID companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from PurchaseRequest r where r.id = :id and r.companyId = :companyId")
    Optional<PurchaseRequest> lock(@Param("id") UUID id, @Param("companyId") UUID companyId);

    long countByCompanyIdAndStatus(UUID companyId, PurchaseRequest.Status status);

    @Query("""
            select r from PurchaseRequest r where r.companyId = :companyId
              and (:requesterId is null or r.requesterId = :requesterId)
              and (:status is null or r.status = :status)
              and (:q is null or lower(r.number) like lower(concat('%', cast(:q as string), '%'))
                   or lower(coalesce(r.reason, '')) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<PurchaseRequest> search(@Param("companyId") UUID companyId, @Param("requesterId") UUID requesterId,
            @Param("status") PurchaseRequest.Status status, @Param("q") String q, Pageable pageable);
}
