package com.company.erp.modules.leave.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.leave.domain.LeaveRequest;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, UUID> {

    Optional<LeaveRequest> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("""
            select r from LeaveRequest r where r.companyId = :companyId
              and (:status is null or r.status = :status)
              and (:employeeId is null or r.employeeId = :employeeId)
              and r.endDate >= :from
              and r.startDate <= :to
              and (:restrict = false or r.employeeId in :employeeIds)
            """)
    Page<LeaveRequest> search(@Param("companyId") UUID companyId, @Param("status") LeaveRequest.Status status,
            @Param("employeeId") UUID employeeId, @Param("from") LocalDate from, @Param("to") LocalDate to,
            @Param("restrict") boolean restrict, @Param("employeeIds") Collection<UUID> employeeIds, Pageable pageable);

    @Query("""
            select count(r) > 0 from LeaveRequest r where r.companyId = :companyId and r.employeeId = :employeeId
              and r.status in ('PENDING', 'APPROVED') and r.startDate <= :end and r.endDate >= :start
            """)
    boolean overlaps(@Param("companyId") UUID companyId, @Param("employeeId") UUID employeeId,
            @Param("start") LocalDate start, @Param("end") LocalDate end);

    @Query("""
            select coalesce(sum(r.days), 0) from LeaveRequest r where r.companyId = :companyId and r.employeeId = :employeeId
              and r.leaveTypeId = :typeId and r.status = :status and r.startDate between :from and :to
            """)
    BigDecimal sumDays(@Param("companyId") UUID companyId, @Param("employeeId") UUID employeeId, @Param("typeId") UUID typeId,
            @Param("status") LeaveRequest.Status status, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("""
            select r from LeaveRequest r where r.companyId = :companyId and r.employeeId = :employeeId
              and r.status = 'APPROVED' and r.startDate <= :to and r.endDate >= :from
            """)
    List<LeaveRequest> approvedOverlapping(@Param("companyId") UUID companyId, @Param("employeeId") UUID employeeId,
            @Param("from") LocalDate from, @Param("to") LocalDate to);

    long countByCompanyIdAndStatus(UUID companyId, LeaveRequest.Status status);

    /** Serializes quota checks per employee (transaction-scoped advisory lock). */
    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended(cast(:key as text), 0))) x", nativeQuery = true)
    Integer lockEmployee(@Param("key") String key);
}
