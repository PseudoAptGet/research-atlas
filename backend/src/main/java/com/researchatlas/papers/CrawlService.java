package com.researchatlas.papers;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
class CrawlService {
    private static final Logger log = LoggerFactory.getLogger(CrawlService.class);
    private final OpenAlexClient openAlex;
    private final ArxivMetadataClient arxiv;
    private final CrawlRepository repository;

    CrawlService(OpenAlexClient openAlex, ArxivMetadataClient arxiv, CrawlRepository repository) {
        this.openAlex = openAlex;
        this.arxiv = arxiv;
        this.repository = repository;
    }

    UUID start(CrawlRequest request) {
        String seed = OpenAlexClient.normalizeArxivId(request.seedArxivId());
        if (seed == null) throw new IllegalArgumentException("Enter a valid arXiv ID or arXiv URL.");
        CrawlBoundary boundary = CrawlBoundary.from(request);
        log.info("crawl.seed_lookup_started arxiv_id={}", seed);
        OpenAlexCandidate resolved = openAlex.resolve(seed);
        Map<String, PaperMetadata> metadata = arxiv.fetch(List.of(resolved));
        PaperMetadata paper = metadata.get(seed);
        if (paper == null) throw new IllegalArgumentException("arXiv did not return metadata for that paper.");
        repository.upsertPaper(paper, resolved.citationCount());

        UUID runId = repository.createRun(seed, boundary, resolved.citationCount());
        log.info("crawl.started run_id={} seed={} prev_depth={} future_depth={} prev_fan_out=[{},{},{}] future_fan_out=[{},{},{}] seed_citations={}",
                runId, seed, boundary.prevWorkMaxDepth(), boundary.futureWorkMaxDepth(),
                boundary.prevWorkFanOutL1(), boundary.prevWorkFanOutL2(), boundary.prevWorkFanOutL3(),
                boundary.futureWorkFanOutL1(), boundary.futureWorkFanOutL2(), boundary.futureWorkFanOutL3(),
                resolved.citationCount());
        process(runId);
        return runId;
    }

    void retry(UUID runId) {
        repository.retry(runId);
        process(runId);
    }

    private void process(UUID runId) {
        long runStartedAt = System.nanoTime();
        repository.markRunning(runId);
        CrawlRunView run = repository.run(runId).orElseThrow();
        CrawlBoundary boundary = new CrawlBoundary(run.prevWorkMaxDepth(), run.futureWorkMaxDepth(),
                run.prevWorkFanOutL1(), run.prevWorkFanOutL2(), run.prevWorkFanOutL3(),
                run.futureWorkFanOutL1(), run.futureWorkFanOutL2(), run.futureWorkFanOutL3());
        try {
            while (true) {
                var maybePaper = repository.claimNextPaper(runId);
                if (maybePaper.isEmpty()) break;
                RunPaperWork work = maybePaper.get();
                long paperStartedAt = System.nanoTime();
                log.info("crawl.paper_started run_id={} arxiv_id={} direction={} layer={} attempt={}",
                        runId, work.arxivId(), work.direction(), work.layer(), work.attempts());
                int queued = 0;
                try {
                    if (work.direction().equals("seed")) {
                        if (boundary.prevWorkMaxDepth() > 0) queued += expandDirection(runId, work.arxivId(), "prev", 1, boundary).queued();
                        if (boundary.futureWorkMaxDepth() > 0) queued += expandDirection(runId, work.arxivId(), "future", 1, boundary).queued();
                    } else if (work.layer() < boundary.maxDepth(work.direction())) {
                        queued += expandDirection(runId, work.arxivId(), work.direction(), work.layer() + 1, boundary).queued();
                    }
                    repository.completeWork(runId, work);
                    log.info("crawl.paper_completed run_id={} arxiv_id={} direction={} layer={} newly_queued={} elapsed_ms={}",
                            runId, work.arxivId(), work.direction(), work.layer(), queued,
                            elapsedMillis(paperStartedAt));
                } catch (RuntimeException error) {
                    repository.failWork(runId, work);
                    log.error("crawl.paper_failed run_id={} arxiv_id={} direction={} layer={}",
                            runId, work.arxivId(), work.direction(), work.layer(), error);
                    throw error;
                }
            }
            repository.finishRun(runId);
            CrawlRunView finished = repository.run(runId).orElseThrow();
            log.info("crawl.completed run_id={} seed={} status={} papers={} expanded={} elapsed_ms={}",
                    runId, run.seedArxivId(), finished.status(), finished.paperCount(),
                    finished.completedSteps(), elapsedMillis(runStartedAt));
        } catch (RuntimeException error) {
            repository.failRun(runId, error.getMessage() == null ? "Crawl failed." : error.getMessage());
            log.error("crawl.failed run_id={} seed={} elapsed_ms={}", runId, run.seedArxivId(),
                    elapsedMillis(runStartedAt), error);
        }
    }

    private ExpansionStats expandDirection(UUID runId, String parentId, String direction, int layer, CrawlBoundary boundary) {
        int cap = boundary.fanOut(direction, layer);
        long startedAt = System.nanoTime();
        List<OpenAlexCandidate> candidates = openAlex.neighbors(repository.openAlexId(parentId), direction, cap);
        Map<String, PaperMetadata> metadata = arxiv.fetch(candidates);
        int queued = 0;
        int alreadyInRun = 0;
        int missingMetadata = 0;
        for (OpenAlexCandidate candidate : candidates) {
            PaperMetadata paper = metadata.get(candidate.arxivId());
            if (paper == null) {
                missingMetadata++;
                continue;
            }
            repository.upsertPaper(paper, candidate.citationCount());
            if (repository.addToRun(runId, paper, parentId, direction, layer, candidate.citationCount())) queued++;
            else alreadyInRun++;
        }
        log.info("crawl.expansion_completed run_id={} parent={} direction={} layer={} fan_out_cap={} selected_candidates={} metadata_found={} newly_queued={} already_in_run={} missing_metadata={} elapsed_ms={}",
                runId, parentId, direction, layer, cap, candidates.size(), metadata.size(), queued,
                alreadyInRun, missingMetadata, elapsedMillis(startedAt));
        return new ExpansionStats(queued);
    }

    private static long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    private record ExpansionStats(int queued) {}
}
