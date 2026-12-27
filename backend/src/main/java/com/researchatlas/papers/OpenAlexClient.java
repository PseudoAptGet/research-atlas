package com.researchatlas.papers;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class OpenAlexClient {
    private static final String FIELDS = "id,ids,cited_by_count,referenced_works";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private final JsonMapper json;
    private final String apiKey;

    OpenAlexClient(JsonMapper json, @Value("${openalex.api-key:}") String apiKey) {
        this.json = json;
        this.apiKey = apiKey;
    }

    OpenAlexCandidate resolve(String arxivId) {
        JsonNode response = get("/works?filter=ids.arxiv:" + encode(arxivId)
                + "&select=" + encode(FIELDS) + "&per-page=1");
        JsonNode first = response.path("results").path(0);
        if (first.isMissingNode()) throw new IllegalArgumentException("OpenAlex could not resolve that arXiv paper.");
        return candidate(first);
    }

    List<OpenAlexCandidate> neighbors(String openAlexId, String direction, int cap) {
        if (direction.equals("prev")) return references(openAlexId, cap);
        return citingWorks(openAlexId, cap);
    }

    private List<OpenAlexCandidate> references(String openAlexId, int cap) {
        JsonNode current = get("/works/" + encode(openAlexId) + "?select=" + encode("referenced_works"));
        List<String> ids = new ArrayList<>();
        current.path("referenced_works").forEach(node -> ids.add(node.asText().replace("https://openalex.org/", "")));
        List<OpenAlexCandidate> found = new ArrayList<>();
        for (int start = 0; start < ids.size(); start += 100) {
            List<String> chunk = ids.subList(start, Math.min(start + 100, ids.size()));
            String query = String.join("|", chunk);
            JsonNode response = get("/works?filter=openalex_id:" + encode(query) + "&select=" + encode(FIELDS) + "&per-page=100");
            response.path("results").forEach(node -> found.add(candidate(node)));
        }
        return rankAndCap(found, cap);
    }

    private List<OpenAlexCandidate> citingWorks(String openAlexId, int cap) {
        List<OpenAlexCandidate> found = new ArrayList<>();
        String cursor = "*";
        int pages = 0;
        while (found.stream().filter(c -> c.arxivId() != null).count() < cap && pages++ < 30) {
            String url = "/works?filter=cites:" + encode(openAlexId)
                    + "&sort=cited_by_count:desc&per-page=100&select=" + encode(FIELDS)
                    + "&cursor=" + encode(cursor);
            JsonNode response = get(url);
            response.path("results").forEach(node -> found.add(candidate(node)));
            cursor = response.path("meta").path("next_cursor").asText("");
            if (cursor.isBlank()) break;
        }
        return rankAndCap(found, cap);
    }

    private List<OpenAlexCandidate> rankAndCap(List<OpenAlexCandidate> candidates, int cap) {
        return candidates.stream().filter(candidate -> candidate.arxivId() != null)
                .collect(java.util.stream.Collectors.toMap(OpenAlexCandidate::arxivId, c -> c,
                        (left, right) -> left.citationCount() >= right.citationCount() ? left : right))
                .values().stream().sorted(Comparator.comparingLong(OpenAlexCandidate::citationCount).reversed()
                        .thenComparing(OpenAlexCandidate::arxivId)).limit(cap).toList();
    }

    private OpenAlexCandidate candidate(JsonNode node) {
        String id = node.path("id").asText("").replace("https://openalex.org/", "");
        String rawArxiv = node.path("ids").path("arxiv").asText("");
        String arxivId = normalizeArxivId(rawArxiv);
        return new OpenAlexCandidate(id, arxivId, Math.max(0, node.path("cited_by_count").asLong(0)));
    }

    static String normalizeArxivId(String value) {
        if (value == null || value.isBlank()) return null;
        String id = value.trim().replaceFirst("(?i)^https?://(?:www\\.)?arxiv\\.org/(?:abs|pdf)/", "")
                .replaceFirst("(?i)^arxiv:", "").split("[?#]", 2)[0].replaceFirst("(?i)\\.pdf$", "");
        id = id.replaceFirst("v[0-9]+$", "");
        if (!id.matches("(?:[a-zA-Z.-]+/)?[0-9]{4}\\.[0-9]{4,5}|[a-zA-Z.-]+/[0-9]{7}")) return null;
        return id.toLowerCase(Locale.ROOT);
    }

    private JsonNode get(String path) {
        try {
            String query = path.contains("?") ? "&" : "?";
            String url = "https://api.openalex.org" + path
                    + (apiKey.isBlank() ? "" : query + "api_key=" + encode(apiKey));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/json")
                    .header("User-Agent", "arxiv-reader/0.1").GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 429 || response.statusCode() >= 500) {
                throw new IllegalStateException("OpenAlex is temporarily unavailable (HTTP " + response.statusCode() + ").");
            }
            if (response.statusCode() / 100 != 2) throw new IllegalStateException("OpenAlex rejected the request (HTTP " + response.statusCode() + ").");
            return json.readTree(response.body());
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read the OpenAlex response.", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("OpenAlex request was interrupted.", ex);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
