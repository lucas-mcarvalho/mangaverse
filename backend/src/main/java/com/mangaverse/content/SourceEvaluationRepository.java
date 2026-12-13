package com.mangaverse.content;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SourceEvaluationRepository extends JpaRepository<SourceEvaluation, UUID> {

    Optional<SourceEvaluation> findByContentIdAndProviderCodeAndExternalId(UUID contentId, String providerCode, String externalId);

    List<SourceEvaluation> findByContentIdOrderByScoreDesc(UUID contentId);
}
