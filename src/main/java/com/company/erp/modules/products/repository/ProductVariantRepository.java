package com.company.erp.modules.products.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.products.domain.ProductVariant;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, UUID> {

    @Query("select v from ProductVariant v where v.companyId = :companyId and lower(v.sku) = lower(:sku)")
    Optional<ProductVariant> findBySku(@Param("companyId") UUID companyId, @Param("sku") String sku);

    @Query("select v from ProductVariant v where v.companyId = :companyId and lower(v.sku) in :skus")
    List<ProductVariant> findBySkus(@Param("companyId") UUID companyId, @Param("skus") Collection<String> lowerSkus);

    List<ProductVariant> findByCompanyIdAndProductIdOrderByTitleAsc(UUID companyId, UUID productId);

    List<ProductVariant> findByCompanyIdAndProductIdIn(UUID companyId, Collection<UUID> productIds);

    List<ProductVariant> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    Optional<ProductVariant> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("""
            select v from ProductVariant v, Product p where p.id = v.productId and v.companyId = :companyId
              and p.status <> com.company.erp.modules.products.domain.Product.Status.ARCHIVED
              and (lower(coalesce(v.sku, '')) like lower(concat('%', cast(:q as string), '%'))
                   or lower(p.name) like lower(concat('%', cast(:q as string), '%'))
                   or lower(coalesce(v.barcode, '')) = lower(cast(:q as string)))
            order by p.name, v.title
            """)
    List<ProductVariant> lookup(@Param("companyId") UUID companyId, @Param("q") String q, Pageable pageable);
}
