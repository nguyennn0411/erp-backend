package com.company.erp.modules.workflow.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.company.erp.modules.workflow.domain.Question;

public interface QuestionRepository extends JpaRepository<Question, UUID> {

    List<Question> findByProductIdOrderByAskedAtDesc(UUID productId);

    List<Question> findByProductIdInAndAnsweredAtIsNull(Collection<UUID> productIds);

    Optional<Question> findByIdAndCompanyId(UUID id, UUID companyId);
}
