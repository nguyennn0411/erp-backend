package com.company.erp.modules.company;

import java.util.UUID;

/**
 * Published synchronously inside the company creation transaction. The access module reacts by
 * provisioning system roles and the owner membership, so a company never exists without an owner.
 */
public record CompanyCreatedEvent(UUID companyId, UUID ownerUserId) {
}
