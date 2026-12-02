package com.company.erp.modules.products.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.products.domain.ProductCategory;

public interface ProductCategoryRepository extends JpaRepository<ProductCategory, UUID> {

    Optional<ProductCategory> findByIdAndCompanyId(UUID id, UUID companyId);

    List<ProductCategory> findByCompanyIdOrderByNameAsc(UUID companyId);

    @Query("select count(c) > 0 from ProductCategory c where c.companyId = :companyId and lower(c.name) = lower(:name) and c.id <> :exclude")
    boolean nameTaken(@Param("companyId") UUID companyId, @Param("name") String name, @Param("exclude") UUID exclude);
}
