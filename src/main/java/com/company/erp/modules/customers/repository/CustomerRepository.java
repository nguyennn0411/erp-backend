package com.company.erp.modules.customers.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.customers.domain.Customer;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Optional<Customer> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<Customer> findByCompanyIdAndEmail(UUID companyId, String email);

    List<Customer> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    long countByCompanyId(UUID companyId);

    @Query("""
            select c from Customer c where c.companyId = :companyId
              and (:status is null or c.status = :status)
              and (:source is null or c.source = :source)
              and (:storeId is null or exists (select 1 from CustomerStoreLink l where l.customerId = c.id and l.storeId = :storeId))
              and (:q is null or lower(c.fullName) like lower(concat('%', cast(:q as string), '%'))
                   or lower(coalesce(c.email, '')) like lower(concat('%', cast(:q as string), '%'))
                   or coalesce(c.phone, '') like concat('%', cast(:q as string), '%'))
            """)
    Page<Customer> search(@Param("companyId") UUID companyId, @Param("q") String q, @Param("status") Customer.Status status,
            @Param("source") Customer.Source source, @Param("storeId") UUID storeId, Pageable pageable);
}
