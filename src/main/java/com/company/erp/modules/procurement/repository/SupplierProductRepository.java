package com.company.erp.modules.procurement.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.procurement.domain.SupplierProduct;

public interface SupplierProductRepository extends JpaRepository<SupplierProduct, UUID> {

    List<SupplierProduct> findBySupplierIdOrderByCreatedAtAsc(UUID supplierId);

    Optional<SupplierProduct> findBySupplierIdAndVariantId(UUID supplierId, UUID variantId);

    List<SupplierProduct> findByCompanyIdAndVariantId(UUID companyId, UUID variantId);
}
