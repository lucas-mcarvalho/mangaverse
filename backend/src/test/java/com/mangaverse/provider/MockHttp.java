package com.mangaverse.provider;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import com.mangaverse.config.AppProperties;
import com.mangaverse.config.HttpSupport;

import org.springframework.http.client.reactive.ClientHttpRequest;
import org.springframework.http.codec.HttpMessageWriter;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.client.reactive.MockClientHttpRequest;
import org.springframework.web.reactive.function.BodyInserter;
import org.springframework.web.reactive.function.client.ExchangeStrategies;

import reactor.core.publisher.Mono;

/** WebClient com respostas simuladas: nenhum teste depende de sites externos. */
public final class MockHttp {

    public record Reply(int status, String contentType, byte[] body) {
        public static Reply json(String body) {
            return new Reply(200, "application/json", body.getBytes());
        }

        public static Reply status(int status) {
            return new Reply(status, "application/json", "{}".getBytes());
        }
    }

    public final List<URI> requests = new ArrayList<>();
    private final Function<ClientRequest, Reply> handler;

    public MockHttp(Function<ClientRequest, Reply> handler) {
        this.handler = handler;
    }

    public static HttpSupport support() {
        AppProperties props = new AppProperties(null, null,
                new AppProperties.Http("MangaVerse-Test", Duration.ofSeconds(2), Duration.ofSeconds(2), 0), null);
        return new HttpSupport(props, WebClient.builder());
    }

    public WebClient client(String baseUrl) {
        WebClient.Builder b = WebClient.builder().exchangeFunction(req -> {
            requests.add(req.url());
            Reply r = handler.apply(req);
            return Mono.just(ClientResponse.create(HttpStatus.valueOf(r.status()))
                    .header("Content-Type", r.contentType())
                    .body(reactor.core.publisher.Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(r.body()))).build());
        });
        if (baseUrl != null) {
            b.baseUrl(baseUrl);
        }
        return b.build();
    }

    /** Corpo enviado na requisição (ex.: a operação GraphQL), para simular servidores que dependem dele. */
    public static String bodyOf(ClientRequest req) {
        MockClientHttpRequest mock = new MockClientHttpRequest(req.method(), req.url());
        BodyInserter.Context context = new BodyInserter.Context() {
            @Override
            public List<HttpMessageWriter<?>> messageWriters() {
                return ExchangeStrategies.withDefaults().messageWriters();
            }

            @Override
            public java.util.Optional<ServerHttpRequest> serverRequest() {
                return java.util.Optional.empty();
            }

            @Override
            public java.util.Map<String, Object> hints() {
                return java.util.Map.of();
            }
        };
        @SuppressWarnings("unchecked")
        BodyInserter<?, ClientHttpRequest> inserter = (BodyInserter<?, ClientHttpRequest>) req.body();
        inserter.insert(mock, context).block();
        return mock.getBodyAsString().block();
    }
}
