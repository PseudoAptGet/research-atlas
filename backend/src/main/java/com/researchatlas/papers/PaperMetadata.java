package com.researchatlas.papers;

import java.time.Instant;
import java.util.List;

record PaperMetadata(
        String arxivId,
        String openAlexId,
        String title,
        String abstractText,
        List<String> authors,
        List<String> categories,
        Instant submittedAt,
        Instant updatedAt
) {}

record OpenAlexCandidate(String openAlexId, String arxivId, long citationCount) {}

record RunPaperWork(String arxivId, String direction, int layer, int attempts) {}
