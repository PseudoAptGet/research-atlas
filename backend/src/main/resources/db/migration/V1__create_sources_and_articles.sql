CREATE TABLE sources (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_key text NOT NULL UNIQUE,
    name text NOT NULL,
    fetch_type text NOT NULL,
    fetch_config jsonb NOT NULL CHECK (jsonb_typeof(fetch_config) = 'object'),
    enabled boolean NOT NULL DEFAULT true
);

CREATE TABLE articles (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_id bigint NOT NULL REFERENCES sources (id) ON DELETE RESTRICT,
    item_key text NOT NULL,
    title text NOT NULL,
    url text NOT NULL,
    publisher text,
    published_at timestamptz,
    first_seen_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    themes text[] NOT NULL DEFAULT '{}' CHECK (themes <@ ARRAY['news', 'ai', 'software']),
    summary text,
    UNIQUE (source_id, item_key)
);
