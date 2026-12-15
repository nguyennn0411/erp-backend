package com.company.erp.modules.workflow.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.workflow.domain.WorkflowProduct;

public interface WorkflowProductRepository extends JpaRepository<WorkflowProduct, UUID> {

    List<WorkflowProduct> findByCompanyIdOrderByCodeAsc(UUID companyId);

    List<WorkflowProduct> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    Optional<WorkflowProduct> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("select count(p) > 0 from WorkflowProduct p where p.companyId = :companyId and upper(p.code) = upper(:code)")
    boolean codeTaken(@Param("companyId") UUID companyId, @Param("code") String code);

    /** Serializes C2 changes of a product with the tasks that depend on it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from WorkflowProduct p where p.id = :id and p.companyId = :companyId")
    Optional<WorkflowProduct> lock(@Param("id") UUID id, @Param("companyId") UUID companyId);
}
