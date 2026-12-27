# Research Atlas

Research Atlas builds an arXiv-only paper corpus by following citations from a seed paper. OpenAlex supplies citation links and provider-reported citation counts; the arXiv API supplies canonical paper metadata. Paper metadata is shared across runs, while each run records one layer and direction for each paper it discovers.

## Run locally

Requirements: Java 21+, Maven, Node.js, and local PostgreSQL.

The configured database is `temp_experimentation` on localhost. Set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` to use another database. Flyway creates the `update_reader` schema and applies versioned migrations. V4 removes the unused legacy `sources` and `articles` tables; `flyway_schema_history` remains so Flyway can track applied migrations.

```sh
cd frontend && npm install
cd ..
./dev.sh
```

Open the Vite URL printed in the terminal. Start a crawl with an arXiv ID or URL. The initial boundary defaults to one previous-work layer and three future-work layers, with a per-paper fan-out of 10 at each layer. All depths and fan-outs can be changed in the form.

OpenAlex works without a key for small local crawls. Set `OPENALEX_API_KEY` for a dedicated API budget.

## API

- `POST /api/crawls` runs a persisted crawl on the request thread and returns its final status.
- `GET /api/crawls/{id}` reports run status and progress.
- `POST /api/crawls/{id}/retry` resumes failed paper work.
- `GET /api/papers?q=transformer&limit=100` searches collected titles and abstracts.
- `GET /api/papers/count` reports the corpus size.

A crawl includes only records with resolvable arXiv IDs. At each layer, eligible candidates are ranked by OpenAlex's reported citation count, then by arXiv ID for a stable tie-break. The provider count and observation time are stored on the run-paper record. A run has one row per arXiv paper; a repeated citation path hits the `(run_id, arxiv_id)` unique key and does not schedule the paper again. If a paper is reached from both directions, its first discovery owns the run direction and layer. Global paper metadata is shared across runs.
