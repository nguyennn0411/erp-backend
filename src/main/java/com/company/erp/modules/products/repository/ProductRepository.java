package com.company.erp.modules.products.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.products.domain.Product;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    Optional<Product> findByIdAndCompanyId(UUID id, UUID companyId);

    List<Product> findByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    long countByCompanyId(UUID companyId);

    @Query("""
            select p from Product p where p.companyId = :companyId
              and (:status is null or p.status = :status)
              and (:categoryId is null or p.categoryId = :categoryId)
              and (:brandId is null or p.brandId = :brandId)
              and (:storeId is null or exists (select 1 from StoreProductListing l where l.productId = p.id
                   and l.storeId = :storeId and l.deletedAt is null))
              and (:q is null or lower(p.name) like lower(concat('%', cast(:q as string), '%'))
                   or exists (select 1 from ProductVariant v where v.productId = p.id
                              and lower(coalesce(v.sku, '')) like lower(concat('%', cast(:q as string), '%'))))
            """)
    Page<Product> search(@Param("companyId") UUID companyId, @Param("q") String q, @Param("status") Product.Status status,
            @Param("storeId") UUID storeId, @Param("categoryId") UUID categoryId, @Param("brandId") UUID brandId,
            Pageable pageable);

    boolean existsByCompanyIdAndCategoryId(UUID companyId, UUID categoryId);

    boolean existsByCompanyIdAndBrandId(UUID companyId, UUID brandId);
}
