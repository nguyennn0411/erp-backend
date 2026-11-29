package com.company.erp.modules.tasks;

import java.time.LocalDate;
import java.util.UUID;

/** Public statistics API of the tasks module for the current user (dashboard). */
public interface TaskStatistics {

    long myOpenTasks(UUID companyId);

    long myOverdueTasks(UUID companyId, LocalDate today);
}
