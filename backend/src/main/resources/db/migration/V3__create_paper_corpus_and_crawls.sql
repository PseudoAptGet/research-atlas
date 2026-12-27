CREATE TABLE update_reader.papers (
    arxiv_id text PRIMARY KEY,
    openalex_id text NOT NULL UNIQUE,
    title text NOT NULL,
    abstract_text text NOT NULL DEFAULT '',
    authors text[] NOT NULL DEFAULT '{}',
    categories text[] NOT NULL DEFAULT '{}',
    submitted_at timestamptz,
    updated_at timestamptz,
    citation_count bigint NOT NULL DEFAULT 0 CHECK (citation_count >= 0),
    citation_count_observed_at timestamptz NOT NULL,
    first_seen_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    metadata_fetched_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    search_document tsvector GENERATED ALWAYS AS (
        to_tsvector('simple'::regconfig, title || ' ' || abstract_text)
    ) STORED
);

CREATE INDEX papers_search_document_idx ON update_reader.papers USING gin (search_document);
CREATE INDEX papers_submitted_at_idx ON update_reader.papers (submitted_at DESC);

CREATE TABLE update_reader.crawl_runs (
    id uuid PRIMARY KEY,
    seed_arxiv_id text NOT NULL,
    status text NOT NULL CHECK (status IN ('queued', 'running', 'succeeded', 'failed')),
    prev_work_max_depth smallint NOT NULL CHECK (prev_work_max_depth BETWEEN 0 AND 3),
    future_work_max_depth smallint NOT NULL CHECK (future_work_max_depth BETWEEN 0 AND 3),
    prev_work_fan_out_l1 integer NOT NULL CHECK (prev_work_fan_out_l1 BETWEEN 1 AND 1000),
    prev_work_fan_out_l2 integer NOT NULL CHECK (prev_work_fan_out_l2 BETWEEN 1 AND 1000),
    prev_work_fan_out_l3 integer NOT NULL CHECK (prev_work_fan_out_l3 BETWEEN 1 AND 1000),
    future_work_fan_out_l1 integer NOT NULL CHECK (future_work_fan_out_l1 BETWEEN 1 AND 1000),
    future_work_fan_out_l2 integer NOT NULL CHECK (future_work_fan_out_l2 BETWEEN 1 AND 1000),
    future_work_fan_out_l3 integer NOT NULL CHECK (future_work_fan_out_l3 BETWEEN 1 AND 1000),
    error_message text,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at timestamptz,
    finished_at timestamptz
);

CREATE TABLE update_reader.run_papers (
    run_id uuid NOT NULL REFERENCES update_reader.crawl_runs (id) ON DELETE CASCADE,
    arxiv_id text NOT NULL REFERENCES update_reader.papers (arxiv_id) ON DELETE CASCADE,
    discovered_from_arxiv_id text REFERENCES update_reader.papers (arxiv_id),
    direction text NOT NULL CHECK (direction IN ('seed', 'prev', 'future')),
    layer smallint NOT NULL CHECK (layer BETWEEN 0 AND 3),
    provider_citation_count bigint NOT NULL CHECK (provider_citation_count >= 0),
    citation_count_observed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    work_status text NOT NULL DEFAULT 'pending' CHECK (work_status IN ('pending', 'processing', 'done', 'failed')),
    attempts integer NOT NULL DEFAULT 0,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (run_id, arxiv_id)
);

CREATE INDEX run_papers_work_idx ON update_reader.run_papers (run_id, work_status, layer, arxiv_id);
