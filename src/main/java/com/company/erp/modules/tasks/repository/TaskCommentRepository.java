package com.company.erp.modules.tasks.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.tasks.domain.TaskComment;

public interface TaskCommentRepository extends JpaRepository<TaskComment, UUID> {

    List<TaskComment> findByCompanyIdAndTaskIdOrderByCreatedAtAsc(UUID companyId, UUID taskId);

    Optional<TaskComment> findByIdAndCompanyIdAndTaskId(UUID id, UUID companyId, UUID taskId);

    long countByCompanyIdAndTaskId(UUID companyId, UUID taskId);
}
