package com.company.erp.modules.attendance.repository;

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

import com.company.erp.modules.attendance.domain.AttendanceRecord;

public interface AttendanceRecordRepository extends JpaRepository<AttendanceRecord, UUID> {

    Optional<AttendanceRecord> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<AttendanceRecord> findByCompanyIdAndEmployeeIdAndWorkDate(UUID companyId, UUID employeeId, LocalDate date);

    List<AttendanceRecord> findByCompanyIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDateDesc(UUID companyId, UUID employeeId,
            LocalDate from, LocalDate to);

    @Query("""
            select r from AttendanceRecord r where r.companyId = :companyId
              and r.workDate between :from and :to
              and (:employeeId is null or r.employeeId = :employeeId)
              and (:status is null or r.status = :status)
              and (:restrict = false or r.employeeId in :employeeIds)
            """)
    Page<AttendanceRecord> search(@Param("companyId") UUID companyId, @Param("from") LocalDate from, @Param("to") LocalDate to,
            @Param("employeeId") UUID employeeId, @Param("status") AttendanceRecord.Status status,
            @Param("restrict") boolean restrict, @Param("employeeIds") Collection<UUID> employeeIds, Pageable pageable);

    @Query("""
            select count(r) from AttendanceRecord r where r.companyId = :companyId and r.employeeId = :employeeId
              and r.workDate between :from and :to and r.status in ('PRESENT', 'LATE')
            """)
    long countPresent(@Param("companyId") UUID companyId, @Param("employeeId") UUID employeeId,
            @Param("from") LocalDate from, @Param("to") LocalDate to);

    interface SummaryRow {
        UUID getEmployeeId();

        long getPresent();

        long getLate();

        long getAbsent();

        long getWorkedMinutes();
    }

    @Query(value = """
            select employee_id as employeeId,
                   count(*) filter (where status = 'PRESENT') as present,
                   count(*) filter (where status = 'LATE') as late,
                   count(*) filter (where status = 'ABSENT') as absent,
                   coalesce(sum(worked_minutes), 0) as workedMinutes
            from attendance_records where company_id = :companyId and work_date between :from and :to
            group by employee_id
            """, nativeQuery = true)
    List<SummaryRow> summary(@Param("companyId") UUID companyId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    long countByCompanyIdAndWorkDateAndCheckInAtIsNotNull(UUID companyId, LocalDate date);
}
