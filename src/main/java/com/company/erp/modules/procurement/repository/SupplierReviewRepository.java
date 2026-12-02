package com.company.erp.modules.procurement.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.company.erp.modules.procurement.domain.SupplierReview;

public interface SupplierReviewRepository extends JpaRepository<SupplierReview, UUID> {

    List<SupplierReview> findBySupplierIdOrderByCreatedAtDesc(UUID supplierId);

    boolean existsByPurchaseOrderId(UUID purchaseOrderId);

    @Query("""
            select r.supplierId as supplierId, count(r) as reviews, avg(r.qualityRating) as quality, avg(r.deliveryRating) as delivery
            from SupplierReview r where r.supplierId in :ids group by r.supplierId
            """)
    List<Rating> ratings(@Param("ids") Collection<UUID> supplierIds);

    interface Rating {
        UUID getSupplierId();

        Long getReviews();

        Double getQuality();

        Double getDelivery();
    }
}
