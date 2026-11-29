package com.company.erp.modules.tasks.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.tasks.domain.ChecklistItem;

public interface ChecklistItemRepository extends JpaRepository<ChecklistItem, UUID> {

    List<ChecklistItem> findByCompanyIdAndTaskIdOrderByPositionAsc(UUID companyId, UUID taskId);

    Optional<ChecklistItem> findByIdAndCompanyIdAndTaskId(UUID id, UUID companyId, UUID taskId);

    List<ChecklistItem> findByCompanyIdAndTaskIdIn(UUID companyId, Collection<UUID> taskIds);

    @Query("select coalesce(max(c.position), -1) from ChecklistItem c where c.taskId = :taskId")
    int maxPosition(@Param("taskId") UUID taskId);
}
