package com.company.erp.modules.tasks.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.tasks.domain.TaskActivity;

public interface TaskActivityRepository extends JpaRepository<TaskActivity, UUID> {

    List<TaskActivity> findByCompanyIdAndTaskIdOrderByCreatedAtDesc(UUID companyId, UUID taskId);
}
