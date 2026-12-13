package com.mangaverse.content;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SourceHuntRepository extends JpaRepository<SourceHunt, UUID> {

    Optional<SourceHunt> findFirstByContentIdOrderByCreatedAtDesc(UUID contentId);

    List<SourceHunt> findByStatusIn(Collection<SourceHuntStatus> statuses);

    /** Última busca em todas as extensões (caçada sem título). */
    Optional<SourceHunt> findFirstByContentIdIsNullOrderByCreatedAtDesc();

    List<SourceHunt> findByContentIdIsNullAndStatusNotIn(Collection<SourceHuntStatus> statuses);

    boolean existsByContentIdAndStatusIn(UUID contentId, Collection<SourceHuntStatus> statuses);
}
