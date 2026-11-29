package com.company.erp.modules.leave.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.leave.domain.LeaveType;

public interface LeaveTypeRepository extends JpaRepository<LeaveType, UUID> {

    Optional<LeaveType> findByIdAndCompanyId(UUID id, UUID companyId);

    List<LeaveType> findByCompanyIdOrderByNameAsc(UUID companyId);

    @Query("select count(t) > 0 from LeaveType t where t.companyId = :companyId and lower(t.code) = lower(:code) and t.id <> :excludeId")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code, @Param("excludeId") UUID excludeId);
}
