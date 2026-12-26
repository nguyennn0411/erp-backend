package com.company.erp.modules.workflow.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.company.erp.modules.workflow.domain.Handoff;
import com.company.erp.modules.workflow.domain.HandoffStatus;

public interface HandoffRepository extends JpaRepository<Handoff, UUID> {

    Optional<Handoff> findByIdAndCompanyId(UUID id, UUID companyId);

    List<Handoff> findByTaskIdInOrderByAttemptAsc(Collection<UUID> taskIds);

    List<Handoff> findByCompanyIdAndStatus(UUID companyId, HandoffStatus status);

    /** Hand-offs sent by or to a person (or everybody's), the latest first. */
    @Query("""
            select h from Handoff h where h.companyId = :companyId and h.status in :statuses
              and (:personId is null or h.receiverId = :personId or h.senderId = :personId)
              and (:taskId is null or h.taskId = :taskId)
            order by h.sentAt desc, h.number desc
            """)
    List<Handoff> search(@Param("companyId") UUID companyId, @Param("statuses") Collection<HandoffStatus> statuses, @Param("personId") UUID personId,
            @Param("taskId") UUID taskId, Pageable limit);
}
