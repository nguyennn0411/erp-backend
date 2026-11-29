package com.company.erp.modules.company;

import java.util.UUID;

/** Published when a branch is deleted so scoped role assignments can be cleaned up. */
public record BranchDeletedEvent(UUID companyId, UUID branchId) {
}
