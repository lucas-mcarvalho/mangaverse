package com.mangaverse.content;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Busca um título em todas as extensões (instaladas ou não) e ordena as fontes pela qualidade de leitura. */
@RestController
@RequestMapping("/api/extension-search")
public class ExtensionSearchController {

    private final ExtensionSearchService service;

    public ExtensionSearchController(ExtensionSearchService service) {
        this.service = service;
    }

    /** {@code limit}: extensões não instaladas a testar (omitido = padrão; -1 = todas). */
    public record StartRequest(String query, Integer limit) {
    }

    @PostMapping
    public ResponseEntity<ExtensionSearchService.SearchResponse> start(@RequestBody StartRequest request) {
        return ResponseEntity.accepted().body(service.start(request.query(), request.limit()));
    }

    @GetMapping
    public ExtensionSearchService.SearchResponse status() {
        return service.status();
    }

    @DeleteMapping
    public ExtensionSearchService.SearchResponse cancel() {
        return service.cancel();
    }
}
