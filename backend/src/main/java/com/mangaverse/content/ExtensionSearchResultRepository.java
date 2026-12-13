package com.mangaverse.content;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ExtensionSearchResultRepository extends JpaRepository<ExtensionSearchResult, UUID> {

    List<ExtensionSearchResult> findBySearchId(UUID searchId);

    Optional<ExtensionSearchResult> findBySearchIdAndProviderCodeAndExternalId(UUID searchId, String providerCode, String externalId);
}
