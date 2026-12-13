package com.mangaverse.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;

import com.mangaverse.integration.FakeProvider;
import com.mangaverse.provider.spi.FetchedImage;
import com.mangaverse.provider.spi.PageRef;
import com.mangaverse.provider.spi.ProviderException;
import com.mangaverse.provider.spi.RemoteChapter;

class SourceEvaluatorTest {

    static List<RemoteChapter> chapters(String... numbers) {
        return java.util.Arrays.stream(numbers).map(n -> FakeProvider.chapter("c" + n, n)).toList();
    }

    @Test
    void downloadsTheFirstPageOfTheLatestChapter() {
        FakeProvider p = new FakeProvider("x") {
            String lastChapter;

            @Override
            public List<PageRef> getPages(String chapterExternalId) {
                lastChapter = chapterExternalId;
                assertThat(chapterExternalId).isEqualTo("c10");
                return super.getPages(chapterExternalId);
            }
        };
        SourceEvaluator.PageTest t = SourceEvaluator.pageTest(p, chapters("2", "10", "9"));
        assertThat(t.ok()).isTrue();
        assertThat(t.error()).isNull();
        assertThat(p.pageFetches.get()).isEqualTo(1);
        assertThat(t.timings()).hasSize(2);
    }

    @Test
    void failsWithoutReadableChapters() {
        assertThat(SourceEvaluator.pageTest(new FakeProvider("x"), List.of()).error()).isEqualTo("Nenhum capítulo legível");
    }

    @Test
    void failsOnTinyEmptyOrNonImagePages() {
        FakeProvider tiny = new FakeProvider("x");
        tiny.tinyPages = true;
        assertThat(SourceEvaluator.pageTest(tiny, chapters("1")).error()).startsWith("Imagem muito pequena");

        FakeProvider empty = new FakeProvider("x") {
            @Override
            public FetchedImage fetchPage(PageRef page) {
                return new FetchedImage(new byte[0], "image/jpeg");
            }
        };
        assertThat(SourceEvaluator.pageTest(empty, chapters("1")).error()).isEqualTo("Imagem vazia");

        FakeProvider html = new FakeProvider("x") {
            @Override
            public FetchedImage fetchPage(PageRef page) {
                return new FetchedImage("<html><body>Just a moment...</body></html>".repeat(200).getBytes(), "text/html");
            }
        };
        assertThat(SourceEvaluator.pageTest(html, chapters("1")).error()).startsWith("Não é uma imagem");
    }

    @Test
    void failsWhenTheSourceThrows() {
        FakeProvider broken = new FakeProvider("x");
        broken.failPages = true;
        SourceEvaluator.PageTest t = SourceEvaluator.pageTest(broken, chapters("1"));
        assertThat(t.ok()).isFalse();
        assertThat(t.error()).isEqualTo("Fonte indisponível (simulado)");
    }

    @Test
    void explainsCommonFailures() {
        assertThat(SourceEvaluator.reason(new ProviderException("s", "Erro do Suwayomi: Failed to bypass Cloudflare"))).isEqualTo("Bloqueada pelo Cloudflare");
        assertThat(SourceEvaluator.reason(new ProviderException("s", "HTTP 404 Not Found"))).isEqualTo("Não encontrada (404)");
        assertThat(SourceEvaluator.reason(new ProviderException("s", "HTTP error 403"))).isEqualTo("Acesso negado (403)");
        assertThat(SourceEvaluator.reason(new RuntimeException(new TimeoutException()))).isEqualTo("Tempo esgotado");
        assertThat(SourceEvaluator.reason(new ProviderException("s", "Tempo limite excedido"))).isEqualTo("Tempo esgotado");
    }
}
