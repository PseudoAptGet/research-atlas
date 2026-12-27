package com.researchatlas.papers;

import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/crawls")
class CrawlController {
    private final CrawlService service;
    private final CrawlRepository repository;

    CrawlController(CrawlService service, CrawlRepository repository) {
        this.service = service;
        this.repository = repository;
    }

    @PostMapping
    ResponseEntity<CrawlRunView> start(@RequestBody CrawlRequest request) {
        try {
            UUID id = service.start(request);
            CrawlRunView run = repository.run(id).orElseThrow();
            return ResponseEntity.ok().location(URI.create("/api/crawls/" + id)).body(run);
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage());
        } catch (IllegalStateException error) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, error.getMessage());
        }
    }

    @GetMapping("/{id}")
    CrawlRunView get(@PathVariable UUID id) {
        return repository.run(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Crawl not found."));
    }

    @PostMapping("/{id}/retry")
    ResponseEntity<CrawlRunView> retry(@PathVariable UUID id) {
        CrawlRunView existing = repository.run(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Crawl not found."));
        if (!existing.status().equals("failed")) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only failed crawls can be retried.");
        service.retry(id);
        return ResponseEntity.ok().location(URI.create("/api/crawls/" + id)).body(repository.run(id).orElseThrow());
    }
}
