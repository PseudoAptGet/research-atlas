package com.researchatlas.papers;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/papers")
class PaperController {
    private final CrawlRepository repository;
    private final JdbcClient jdbc;

    PaperController(CrawlRepository repository, JdbcClient jdbc) {
        this.repository = repository;
        this.jdbc = jdbc;
    }

    @GetMapping
    PaperList list(@RequestParam(required = false) String q,
            @RequestParam(defaultValue = "100") int limit) {
        int boundedLimit = Math.clamp(limit, 1, 500);
        return new PaperList(repository.papers(q, boundedLimit));
    }

    @GetMapping("/count")
    PaperCount count() {
        long count = jdbc.sql("SELECT count(*) FROM update_reader.papers").query(Long.class).single();
        return new PaperCount(count);
    }

    record PaperList(List<PaperView> items) {}
    record PaperCount(long count) {}
}
