package com.researchatlas.papers;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class CrawlService {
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
        OpenAlexCandidate resolved = openAlex.resolve(seed);
        Map<String, PaperMetadata> metadata = arxiv.fetch(List.of(resolved));
        PaperMetadata paper = metadata.get(seed);
        if (paper == null) throw new IllegalArgumentException("arXiv did not return metadata for that paper.");
        repository.upsertPaper(paper, resolved.citationCount());

        UUID runId = repository.createRun(seed, boundary, resolved.citationCount());
        process(runId);
        return runId;
    }

    void retry(UUID runId) {
        repository.retry(runId);
        process(runId);
    }

    private void process(UUID runId) {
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
                try {
                    if (work.direction().equals("seed")) {
                        if (boundary.prevWorkMaxDepth() > 0) expandDirection(runId, work.arxivId(), "prev", 1, boundary);
                        if (boundary.futureWorkMaxDepth() > 0) expandDirection(runId, work.arxivId(), "future", 1, boundary);
                    } else if (work.layer() < boundary.maxDepth(work.direction())) {
                        expandDirection(runId, work.arxivId(), work.direction(), work.layer() + 1, boundary);
                    }
                    repository.completeWork(runId, work);
                } catch (RuntimeException error) {
                    repository.failWork(runId, work);
                    throw error;
                }
            }
            repository.finishRun(runId);
        } catch (RuntimeException error) {
            repository.failRun(runId, error.getMessage() == null ? "Crawl failed." : error.getMessage());
        }
    }

    private void expandDirection(UUID runId, String parentId, String direction, int layer, CrawlBoundary boundary) {
        int cap = boundary.fanOut(direction, layer);
        List<OpenAlexCandidate> candidates = openAlex.neighbors(repository.openAlexId(parentId), direction, cap);
        Map<String, PaperMetadata> metadata = arxiv.fetch(candidates);
        for (OpenAlexCandidate candidate : candidates) {
            PaperMetadata paper = metadata.get(candidate.arxivId());
            if (paper == null) continue;
            repository.upsertPaper(paper, candidate.citationCount());
            repository.addToRun(runId, paper, parentId, direction, layer, candidate.citationCount());
        }
    }
}
