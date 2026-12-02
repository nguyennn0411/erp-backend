package com.company.erp.modules.products.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.products.domain.ProductBrand;

public interface ProductBrandRepository extends JpaRepository<ProductBrand, UUID> {

    Optional<ProductBrand> findByIdAndCompanyId(UUID id, UUID companyId);

    List<ProductBrand> findByCompanyIdOrderByNameAsc(UUID companyId);

    @Query("select count(b) > 0 from ProductBrand b where b.companyId = :companyId and lower(b.name) = lower(:name) and b.id <> :exclude")
    boolean nameTaken(@Param("companyId") UUID companyId, @Param("name") String name, @Param("exclude") UUID exclude);
}
