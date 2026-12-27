import { useEffect, useState } from "react";

const isFanOutValid = (value) => /^[1-9]\d?$/.test(value) && Number(value) <= 10;

async function request(url, options) {
  const response = await fetch(url, options);
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.detail || body.title || "Request failed.");
  return body;
}

function FanOutField({ label, value, error, onChange }) {
  return (
    <label className="field-label">
      {label}
      <input
        type="text"
        inputMode="numeric"
        autoComplete="off"
        value={value}
        onChange={(event) => onChange(event.currentTarget.value)}
        aria-invalid={Boolean(error)}
        aria-describedby={error ? `${label.replaceAll(" ", "-")}-error` : undefined}
        className={error ? "invalid-input" : ""}
      />
      {error && <span className="field-error" id={`${label.replaceAll(" ", "-")}-error`}>{error}</span>}
    </label>
  );
}

function RunPanel({ run, onRetry }) {
  if (!run) return null;
  return (
    <section className="panel run-panel" aria-live="polite">
      <div className="run-heading">
        <div>
          <p className="eyebrow">Crawl run</p>
          <h2>{run.seedArxivId}</h2>
        </div>
        <span className={`status status-${run.status}`}>{run.status}</span>
      </div>
      <div className="run-stats">
        <span><strong>{run.paperCount}</strong> papers found</span>
        <span><strong>{run.completedSteps}</strong> papers expanded</span>
        <span><strong>{run.remainingSteps}</strong> queued</span>
      </div>
      {run.error && <p className="error-text">{run.error}</p>}
      {run.status === "failed" && <button className="secondary-button" onClick={onRetry}>Retry this run</button>}
    </section>
  );
}

function App() {
  const [seedArxivId, setSeedArxivId] = useState("1706.03762");
  const [stage, setStage] = useState(1);
  const [prevWorkMaxDepth, setPrevWorkMaxDepth] = useState("1");
  const [futureWorkMaxDepth, setFutureWorkMaxDepth] = useState(1);
  const [futureFanOut, setFutureFanOut] = useState({ 1: "10", 2: "10", 3: "10" });
  const [prevFanOut, setPrevFanOut] = useState({ 1: "10", 2: "10", 3: "10" });
  const [errors, setErrors] = useState({});
  const [run, setRun] = useState(null);
  const [papers, setPapers] = useState([]);
  const [paperCount, setPaperCount] = useState(0);
  const [query, setQuery] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function loadPapers(search = query) {
    const params = new URLSearchParams({ limit: "100" });
    if (search.trim()) params.set("q", search.trim());
    const [list, count] = await Promise.all([
      request(`/api/papers?${params}`),
      request("/api/papers/count"),
    ]);
    setPapers(list.items);
    setPaperCount(count.count);
  }

  useEffect(() => {
    loadPapers().catch((reason) => setError(reason.message));
  }, []);

  function validateFanOuts(layers) {
    const nextErrors = {};
    for (const [key, value] of Object.entries(layers)) {
      if (!isFanOutValid(value)) nextErrors[key] = "Enter a whole number from 1 to 10.";
    }
    setErrors(nextErrors);
    return Object.keys(nextErrors).length === 0;
  }

  function continueToFanOuts(event) {
    event.preventDefault();
    if (validateFanOuts({ future1: futureFanOut[1] })) setStage(2);
  }

  function boundaryPayload() {
    return {
      prevWorkMaxDepth: Number(prevWorkMaxDepth),
      futureWorkMaxDepth,
      prevWorkFanOutL1: Number(prevFanOut[1]),
      prevWorkFanOutL2: Number(prevFanOut[2]),
      prevWorkFanOutL3: Number(prevFanOut[3]),
      futureWorkFanOutL1: Number(futureFanOut[1]),
      futureWorkFanOutL2: Number(futureFanOut[2]),
      futureWorkFanOutL3: Number(futureFanOut[3]),
    };
  }

  async function startRun(event) {
    event.preventDefault();
    const layers = { future1: futureFanOut[1] };
    for (let layer = 1; layer <= Number(prevWorkMaxDepth); layer += 1) layers[`prev${layer}`] = prevFanOut[layer];
    for (let layer = 2; layer <= futureWorkMaxDepth; layer += 1) layers[`future${layer}`] = futureFanOut[layer];
    if (!validateFanOuts(layers)) return;

    setBusy(true);
    setError("");
    setRun({ id: "starting", seedArxivId, status: "running", paperCount: 0, completedSteps: 0, remainingSteps: 1 });
    try {
      const next = await request("/api/crawls", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ seedArxivId, ...boundaryPayload() }),
      });
      setRun(next);
      await loadPapers();
    } catch (reason) {
      setError(reason.message);
      setRun(null);
    } finally {
      setBusy(false);
    }
  }

  async function retryRun() {
    if (!run) return;
    setError("");
    setRun({ ...run, status: "running", error: null });
    try {
      setRun(await request(`/api/crawls/${run.id}/retry`, { method: "POST" }));
      await loadPapers();
    } catch (reason) {
      setError(reason.message);
    }
  }

  async function searchPapers(event) {
    event.preventDefault();
    try {
      await loadPapers(query);
    } catch (reason) {
      setError(reason.message);
    }
  }

  function updateFanOut(setter, layer, value) {
    setter((current) => ({ ...current, [layer]: value }));
    setErrors((current) => ({ ...current, [`${setter === setPrevFanOut ? "prev" : "future"}${layer}`]: undefined,
      ...(layer === 1 && setter === setFutureFanOut ? { future1: undefined } : {}) }));
  }

  return (
    <main className="page-shell">
      <header className="page-header">
        <div>
          <p className="eyebrow">Research Atlas · Step 1</p>
          <h1>Build a paper trail</h1>
          <p className="lede">Start from an arXiv paper and follow the work it builds on and the work that follows it.</p>
        </div>
        <div className="corpus-count"><strong>{paperCount.toLocaleString()}</strong><span>papers in corpus</span></div>
      </header>

      <section className="panel setup-panel">
        <div className="section-heading">
          <div><p className="eyebrow">New crawl · Step {stage} of 2</p><h2>{stage === 1 ? "Choose a seed and starting boundary" : "Choose follow-up fan-out"}</h2></div>
          <span className="provider-tag">OpenAlex citations · arXiv metadata</span>
        </div>
        {stage === 1 ? (
          <form onSubmit={continueToFanOuts}>
            <label className="seed-label">Seed arXiv ID or URL
              <input value={seedArxivId} onChange={(event) => setSeedArxivId(event.currentTarget.value)} required placeholder="1706.03762" />
            </label>
            <div className="initial-boundary">
              <label className="field-label">Previous-work max depth
                <select value={prevWorkMaxDepth} onChange={(event) => setPrevWorkMaxDepth(event.currentTarget.value)}>
                  <option value="0">0 · Skip previous work</option>
                  <option value="1">1 layer</option>
                  <option value="2">2 layers</option>
                  <option value="3">3 layers</option>
                </select>
                <span className="field-hint">How many generations of references to follow.</span>
              </label>
              <FanOutField label="Future work · layer 1 fan-out" value={futureFanOut[1]}
                error={errors.future1} onChange={(value) => updateFanOut(setFutureFanOut, 1, value)} />
            </div>
            <div className="form-footer">
              <p>Only arXiv papers enter the run. You can set additional layer widths next.</p>
              <button className="primary-button" type="submit">Continue</button>
            </div>
          </form>
        ) : (
          <form onSubmit={startRun}>
            <p className="boundary-summary">Seed <strong>{seedArxivId}</strong> · previous work up to {prevWorkMaxDepth} layer{Number(prevWorkMaxDepth) === 1 ? "" : "s"} · future work through layer {futureWorkMaxDepth}</p>
            <div className="boundary-grid">
              {Number(prevWorkMaxDepth) > 0 && (
                <fieldset>
                  <legend>Previous-work fan-out</legend>
                  {Array.from({ length: Number(prevWorkMaxDepth) }, (_, index) => index + 1).map((layer) => (
                    <FanOutField key={`prev-${layer}`} label={`Layer ${layer} fan-out`} value={prevFanOut[layer]}
                      error={errors[`prev${layer}`]} onChange={(value) => updateFanOut(setPrevFanOut, layer, value)} />
                  ))}
                </fieldset>
              )}
              <fieldset>
                <legend>Future-work fan-out</legend>
                <p className="layer-note">Layer 1 is {futureFanOut[1]} from the seed.</p>
                {Array.from({ length: futureWorkMaxDepth - 1 }, (_, index) => index + 2).map((layer) => (
                  <FanOutField key={`future-${layer}`} label={`Layer ${layer} fan-out`} value={futureFanOut[layer]}
                    error={errors[`future${layer}`]} onChange={(value) => updateFanOut(setFutureFanOut, layer, value)} />
                ))}
                {futureWorkMaxDepth < 3 && <button type="button" className="text-button" onClick={() => setFutureWorkMaxDepth((depth) => depth + 1)}>+ Add future layer {futureWorkMaxDepth + 1}</button>}
                {futureWorkMaxDepth > 1 && <button type="button" className="text-button muted-button" onClick={() => setFutureWorkMaxDepth((depth) => depth - 1)}>Remove last future layer</button>}
              </fieldset>
            </div>
            <div className="form-footer">
              <button type="button" className="secondary-button" onClick={() => setStage(1)}>Back</button>
              <button className="primary-button" type="submit" disabled={busy}>{busy ? "Crawling…" : "Start crawl"}</button>
            </div>
          </form>
        )}
      </section>

      {error && <p className="error-banner" role="alert">{error}</p>}
      <RunPanel run={run} onRetry={retryRun} />

      <section className="papers-section">
        <div className="section-heading">
          <div><p className="eyebrow">Corpus</p><h2>Collected papers</h2></div>
          <form className="search-form" onSubmit={searchPapers}>
            <input value={query} onChange={(event) => setQuery(event.currentTarget.value)} placeholder="Search titles and abstracts" aria-label="Search papers" />
            <button className="secondary-button" type="submit">Search</button>
          </form>
        </div>
        {papers.length === 0 ? <div className="empty-state">No papers yet. Start with a seminal arXiv paper to create the first neighborhood.</div> : (
          <div className="paper-list">
            {papers.map((paper) => (
              <article className="paper-card" key={paper.arxivId}>
                <div className="paper-title-row">
                  <h3>{paper.title}</h3>
                  <a href={`https://arxiv.org/abs/${paper.arxivId}`} target="_blank" rel="noreferrer">arXiv:{paper.arxivId}</a>
                </div>
                <p className="paper-authors">{paper.authors.join(", ") || "Authors unavailable"}</p>
                {paper.abstractText && <p className="paper-abstract">{paper.abstractText}</p>}
                <div className="paper-meta">
                  <span>{paper.submittedAt ? new Date(paper.submittedAt).toLocaleDateString() : "Date unavailable"}</span>
                  <span>{paper.citationCount.toLocaleString()} citations</span>
                  {paper.categories.map((category) => <span className="category-chip" key={category}>{category}</span>)}
                </div>
              </article>
            ))}
          </div>
        )}
      </section>
    </main>
  );
}

export default App;
