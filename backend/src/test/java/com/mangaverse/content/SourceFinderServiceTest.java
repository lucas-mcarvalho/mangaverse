package com.mangaverse.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.mangaverse.common.TextNormalizer;
import com.mangaverse.provider.spi.ContentType;
import com.mangaverse.search.AggregatedResult;

class SourceFinderServiceTest {

    static AggregatedResult group(String title, List<String> alt, ContentType type, String code, String id) {
        return new AggregatedResult(code + ":" + id, title, alt, null, null, type, Set.of("pt-br"), true, null, null, null,
                List.of(new AggregatedResult.SourceRef(code, "Fonte", id, title, null, Set.of("pt-br"), null, false)), 0, null);
    }

    static Set<String> names(String... titles) {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (String t : titles) {
            out.add(TextNormalizer.normalizeTitle(t));
        }
        return out;
    }

    @Test
    void matchesByMainTitleIgnoringAccentsAndCase() {
        Content c = new Content("Shingeki no Kyojin", ContentType.MANGA);
        assertThat(SourceFinderService.sameWork(group("SHINGEKI NO KYOJIN!", List.of(), ContentType.MANGA, "s:1", "1"), c, Set.of())).isTrue();
    }

    @Test
    void matchesWhenTheSourceUsesAnAlternativeTitleOfTheWork() {
        Content c = new Content("Shingeki no Kyojin", ContentType.MANGA);
        // a fonte chama a obra pelo nome em português, que veio como alternativo de uma fonte vinculada
        AggregatedResult ptBr = group("Ataque dos Titãs", List.of(), ContentType.MANGA, "s:2", "9");
        assertThat(SourceFinderService.sameWork(ptBr, c, Set.of())).isFalse();
        assertThat(SourceFinderService.sameWork(ptBr, c, Set.of(), names("Attack on Titan", "Ataque dos Titas"))).isTrue();
    }

    @Test
    void matchesWhenTheSourceListsOurTitleAmongItsAlternatives() {
        Content c = new Content("Solo Leveling", ContentType.MANHWA);
        AggregatedResult g = group("Na Honjaman Level Up", List.of("Only I Level Up", "Solo Leveling"), ContentType.MANHWA, "s:3", "4");
        assertThat(SourceFinderService.sameWork(g, c, Set.of(), Set.of())).isTrue();
    }

    @Test
    void doesNotMatchSpinOffsOrComicsWithTheSameName() {
        Content c = new Content("Batman", ContentType.MANGA);
        assertThat(SourceFinderService.sameWork(group("Batman", List.of(), ContentType.COMIC, "s:4", "1"), c, Set.of(), names("Batman"))).isFalse();
        Content titan = new Content("Shingeki no Kyojin", ContentType.MANGA);
        assertThat(SourceFinderService.sameWork(group("Shingeki no Kyojin: Before the Fall", List.of(), ContentType.MANGA, "s:5", "1"),
                titan, Set.of(), names("Attack on Titan"))).isFalse();
    }

    @Test
    void groupWithALinkedSourceIsTheSameWork() {
        Content c = new Content("Qualquer", ContentType.MANGA);
        assertThat(SourceFinderService.sameWork(group("Outro nome", List.of(), ContentType.MANGA, "mangadex", "abc"), c,
                Set.of("mangadex|abc"), Set.of())).isTrue();
    }
}
