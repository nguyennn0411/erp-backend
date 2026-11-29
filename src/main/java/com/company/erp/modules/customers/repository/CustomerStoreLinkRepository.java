package com.company.erp.modules.customers.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.customers.domain.CustomerStoreLink;

public interface CustomerStoreLinkRepository extends JpaRepository<CustomerStoreLink, UUID> {

    Optional<CustomerStoreLink> findByStoreIdAndExternalId(UUID storeId, String externalId);

    List<CustomerStoreLink> findByCustomerId(UUID customerId);

    List<CustomerStoreLink> findByCustomerIdIn(Collection<UUID> customerIds);

    List<CustomerStoreLink> findByCompanyIdAndStoreId(UUID companyId, UUID storeId);
}
