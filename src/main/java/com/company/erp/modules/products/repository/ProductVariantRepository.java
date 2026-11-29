package com.company.erp.modules.products.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.products.domain.ProductVariant;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, UUID> {

    @Query("select v from ProductVariant v where v.companyId = :companyId and lower(v.sku) = lower(:sku)")
    Optional<ProductVariant> findBySku(@Param("companyId") UUID companyId, @Param("sku") String sku);

    List<ProductVariant> findByCompanyIdAndProductIdOrderByTitleAsc(UUID companyId, UUID productId);

    List<ProductVariant> findByCompanyIdAndProductIdIn(UUID companyId, Collection<UUID> productIds);
}
