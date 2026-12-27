package com.researchatlas.papers;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class CrawlRepository {
    private final JdbcClient jdbc;

    CrawlRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    UUID createRun(String seed, CrawlBoundary b, long seedCitationCount) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO update_reader.crawl_runs (
                    id, seed_arxiv_id, status, prev_work_max_depth, future_work_max_depth,
                    prev_work_fan_out_l1, prev_work_fan_out_l2, prev_work_fan_out_l3,
                    future_work_fan_out_l1, future_work_fan_out_l2, future_work_fan_out_l3)
                VALUES (:id, :seed, 'queued', :prevDepth, :futureDepth, :prev1, :prev2, :prev3,
                    :future1, :future2, :future3)
                """)
                .param("id", id).param("seed", seed).param("prevDepth", b.prevWorkMaxDepth())
                .param("futureDepth", b.futureWorkMaxDepth()).param("prev1", b.prevWorkFanOutL1())
                .param("prev2", b.prevWorkFanOutL2()).param("prev3", b.prevWorkFanOutL3())
                .param("future1", b.futureWorkFanOutL1()).param("future2", b.futureWorkFanOutL2())
                .param("future3", b.futureWorkFanOutL3()).update();
        jdbc.sql("""
                INSERT INTO update_reader.run_papers
                    (run_id, arxiv_id, direction, layer, provider_citation_count, work_status)
                VALUES (:runId, :seed, 'seed', 0, :citationCount, 'pending')
                """).param("runId", id).param("seed", seed).param("citationCount", seedCitationCount).update();
        return id;
    }

    Optional<RunPaperWork> claimNextPaper(UUID runId) {
        return jdbc.sql("""
                WITH next_paper AS (
                    SELECT run_id, arxiv_id, direction, layer
                    FROM update_reader.run_papers
                    WHERE run_id = :runId AND work_status = 'pending'
                    ORDER BY layer, direction, arxiv_id
                    LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE update_reader.run_papers p
                SET work_status = 'processing', attempts = attempts + 1, updated_at = CURRENT_TIMESTAMP
                FROM next_paper n
                WHERE p.run_id = n.run_id AND p.arxiv_id = n.arxiv_id
                RETURNING p.arxiv_id, p.direction, p.layer, p.attempts
                """)
                .param("runId", runId)
                .query((rs, row) -> new RunPaperWork(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getInt(4)))
                .optional();
    }

    String openAlexId(String arxivId) {
        return jdbc.sql("SELECT openalex_id FROM update_reader.papers WHERE arxiv_id = :id")
                .param("id", arxivId).query(String.class).single();
    }

    void upsertPaper(PaperMetadata paper, long citationCount) {
        jdbc.sql("""
                INSERT INTO update_reader.papers (
                    arxiv_id, openalex_id, title, abstract_text, authors, categories,
                    submitted_at, updated_at, citation_count, citation_count_observed_at,
                    metadata_fetched_at)
                VALUES (:arxiv, :openalex, :title, :abstract, CAST(:authors AS text[]),
                    CAST(:categories AS text[]), :submitted, :updated, :count, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                ON CONFLICT (arxiv_id) DO UPDATE SET
                    openalex_id = EXCLUDED.openalex_id,
                    title = EXCLUDED.title,
                    abstract_text = EXCLUDED.abstract_text,
                    authors = EXCLUDED.authors,
                    categories = EXCLUDED.categories,
                    submitted_at = EXCLUDED.submitted_at,
                    updated_at = EXCLUDED.updated_at,
                    citation_count = EXCLUDED.citation_count,
                    citation_count_observed_at = EXCLUDED.citation_count_observed_at,
                    metadata_fetched_at = EXCLUDED.metadata_fetched_at
                """)
                .param("arxiv", paper.arxivId()).param("openalex", paper.openAlexId())
                .param("title", paper.title()).param("abstract", paper.abstractText())
                .param("authors", pgArray(paper.authors())).param("categories", pgArray(paper.categories()))
                .param("submitted", timestamp(paper.submittedAt())).param("updated", timestamp(paper.updatedAt()))
                .param("count", citationCount).update();
    }

    boolean addToRun(UUID runId, PaperMetadata paper, String parentArxivId, String direction,
            int layer, long citationCount) {
        return jdbc.sql("""
                INSERT INTO update_reader.run_papers (
                    run_id, arxiv_id, discovered_from_arxiv_id, direction, layer,
                    provider_citation_count, work_status)
                VALUES (:runId, :arxiv, :parent, :direction, :layer, :citationCount, 'pending')
                ON CONFLICT (run_id, arxiv_id) DO NOTHING
                """)
                .param("runId", runId).param("arxiv", paper.arxivId()).param("parent", parentArxivId)
                .param("direction", direction).param("layer", layer).param("citationCount", citationCount)
                .update() == 1;
    }

    void completeWork(UUID runId, RunPaperWork item) {
        jdbc.sql("""
                UPDATE update_reader.run_papers SET work_status = 'done', updated_at = CURRENT_TIMESTAMP
                WHERE run_id = :runId AND arxiv_id = :arxiv
                """).param("runId", runId).param("arxiv", item.arxivId()).update();
    }

    void failWork(UUID runId, RunPaperWork item) {
        jdbc.sql("""
                UPDATE update_reader.run_papers SET work_status = 'failed', updated_at = CURRENT_TIMESTAMP
                WHERE run_id = :runId AND arxiv_id = :arxiv
                """).param("runId", runId).param("arxiv", item.arxivId()).update();
    }

    void markRunning(UUID id) {
        jdbc.sql("UPDATE update_reader.crawl_runs SET status = 'running', started_at = COALESCE(started_at, CURRENT_TIMESTAMP) WHERE id = :id")
                .param("id", id).update();
    }

    void finishRun(UUID id) {
        jdbc.sql("UPDATE update_reader.crawl_runs SET status = 'succeeded', finished_at = CURRENT_TIMESTAMP WHERE id = :id")
                .param("id", id).update();
    }

    void failRun(UUID id, String message) {
        jdbc.sql("UPDATE update_reader.crawl_runs SET status = 'failed', error_message = :message, finished_at = CURRENT_TIMESTAMP WHERE id = :id")
                .param("id", id).param("message", message.substring(0, Math.min(message.length(), 1000))).update();
    }

    Optional<CrawlRunView> run(UUID id) {
        return jdbc.sql("""
                SELECT r.id, r.seed_arxiv_id, r.status, r.error_message, r.created_at, r.started_at, r.finished_at,
                    r.prev_work_max_depth, r.future_work_max_depth,
                    r.prev_work_fan_out_l1, r.prev_work_fan_out_l2, r.prev_work_fan_out_l3,
                    r.future_work_fan_out_l1, r.future_work_fan_out_l2, r.future_work_fan_out_l3,
                    (SELECT count(*) FROM update_reader.run_papers p WHERE p.run_id = r.id AND p.work_status = 'done') AS completed_steps,
                    (SELECT count(*) FROM update_reader.run_papers p WHERE p.run_id = r.id AND p.work_status IN ('pending','processing')) AS remaining_steps,
                    (SELECT count(*) FROM update_reader.run_papers p WHERE p.run_id = r.id) AS paper_count
                FROM update_reader.crawl_runs r WHERE r.id = :id
                """)
                .param("id", id).query(this::mapRun).optional();
    }

    void retry(UUID id) {
        jdbc.sql("UPDATE update_reader.run_papers SET work_status = 'pending', updated_at = CURRENT_TIMESTAMP WHERE run_id = :id AND work_status IN ('failed','processing')")
                .param("id", id).update();
        jdbc.sql("UPDATE update_reader.crawl_runs SET status = 'queued', error_message = NULL, finished_at = NULL WHERE id = :id AND status = 'failed'")
                .param("id", id).update();
    }

    List<PaperView> papers(String query, int limit) {
        String search = query == null ? "" : query.trim();
        if (search.isBlank()) {
            return jdbc.sql("SELECT arxiv_id, title, abstract_text, authors, categories, submitted_at, citation_count FROM update_reader.papers ORDER BY submitted_at DESC NULLS LAST, arxiv_id LIMIT :limit")
                    .param("limit", limit).query(this::mapPaper).list();
        }
        return jdbc.sql("""
                SELECT arxiv_id, title, abstract_text, authors, categories, submitted_at, citation_count
                FROM update_reader.papers
                WHERE search_document @@ websearch_to_tsquery('simple'::regconfig, :query)
                ORDER BY ts_rank(search_document, websearch_to_tsquery('simple'::regconfig, :query)) DESC,
                    citation_count DESC, arxiv_id
                LIMIT :limit
                """).param("query", search).param("limit", limit).query(this::mapPaper).list();
    }

    private CrawlRunView mapRun(ResultSet rs, int row) throws SQLException {
        return new CrawlRunView(rs.getObject("id", UUID.class), rs.getString("seed_arxiv_id"), rs.getString("status"),
                rs.getString("error_message"), rs.getTimestamp("created_at").toInstant(), instant(rs, "started_at"), instant(rs, "finished_at"),
                rs.getInt("prev_work_max_depth"), rs.getInt("future_work_max_depth"),
                rs.getInt("prev_work_fan_out_l1"), rs.getInt("prev_work_fan_out_l2"), rs.getInt("prev_work_fan_out_l3"),
                rs.getInt("future_work_fan_out_l1"), rs.getInt("future_work_fan_out_l2"), rs.getInt("future_work_fan_out_l3"),
                rs.getInt("completed_steps"), rs.getInt("remaining_steps"), rs.getInt("paper_count"));
    }

    private PaperView mapPaper(ResultSet rs, int row) throws SQLException {
        return new PaperView(rs.getString("arxiv_id"), rs.getString("title"), rs.getString("abstract_text"),
                List.of((String[]) rs.getArray("authors").getArray()), List.of((String[]) rs.getArray("categories").getArray()),
                instant(rs, "submitted_at"), rs.getLong("citation_count"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static String pgArray(List<String> values) {
        return "{" + values.stream().map(v -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .collect(java.util.stream.Collectors.joining(",")) + "}";
    }
}

record CrawlRunView(UUID id, String seedArxivId, String status, String error, Instant createdAt,
        Instant startedAt, Instant finishedAt, int prevWorkMaxDepth, int futureWorkMaxDepth,
        int prevWorkFanOutL1, int prevWorkFanOutL2, int prevWorkFanOutL3,
        int futureWorkFanOutL1, int futureWorkFanOutL2, int futureWorkFanOutL3,
        int completedSteps, int remainingSteps, int paperCount) {}

record PaperView(String arxivId, String title, String abstractText, List<String> authors,
        List<String> categories, Instant submittedAt, long citationCount) {}
