package com.researchatlas.papers;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

@Component
class ArxivMetadataClient {
    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private static final String ARXIV = "http://arxiv.org/schemas/atom";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    Map<String, PaperMetadata> fetch(List<OpenAlexCandidate> candidates) {
        if (candidates.isEmpty()) return Map.of();
        List<OpenAlexCandidate> unique = candidates.stream().collect(java.util.stream.Collectors.toMap(
                OpenAlexCandidate::arxivId, c -> c, (first, ignored) -> first, LinkedHashMap::new)).values().stream().toList();
        Map<String, PaperMetadata> result = new LinkedHashMap<>();
        for (int start = 0; start < unique.size(); start += 100) {
            result.putAll(fetchBatch(unique.subList(start, Math.min(start + 100, unique.size()))));
        }
        return result;
    }

    private Map<String, PaperMetadata> fetchBatch(List<OpenAlexCandidate> candidates) {
        String ids = candidates.stream().map(OpenAlexCandidate::arxivId).reduce((a, b) -> a + "," + b).orElse("");
        String url = "https://export.arxiv.org/api/query?id_list=" + URLEncoder.encode(ids, StandardCharsets.UTF_8)
                + "&max_results=100";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "arxiv-reader/0.1").GET().build();
            HttpResponse<java.io.InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() / 100 != 2) throw new IllegalStateException("arXiv metadata request failed (HTTP " + response.statusCode() + ").");
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            Element root;
            try (var body = response.body()) {
                root = factory.newDocumentBuilder().parse(body).getDocumentElement();
            }
            Map<String, PaperMetadata> papers = new LinkedHashMap<>();
            NodeList entries = root.getElementsByTagNameNS(ATOM, "entry");
            for (int i = 0; i < entries.getLength(); i++) {
                Element entry = (Element) entries.item(i);
                String id = OpenAlexClient.normalizeArxivId(text(entry, ATOM, "id"));
                if (id == null) continue;
                List<String> authors = new ArrayList<>();
                NodeList authorNodes = entry.getElementsByTagNameNS(ATOM, "author");
                for (int j = 0; j < authorNodes.getLength(); j++) {
                    Element author = (Element) authorNodes.item(j);
                    String name = childText(author, ATOM, "name");
                    if (!name.isBlank()) authors.add(name);
                }
                List<String> categories = new ArrayList<>();
                NodeList categoryNodes = entry.getElementsByTagNameNS(ARXIV, "primary_category");
                if (categoryNodes.getLength() > 0) categories.add(((Element) categoryNodes.item(0)).getAttribute("term"));
                NodeList allCategories = entry.getElementsByTagNameNS(ATOM, "category");
                for (int j = 0; j < allCategories.getLength(); j++) {
                    String term = ((Element) allCategories.item(j)).getAttribute("term");
                    if (!term.isBlank() && !categories.contains(term)) categories.add(term);
                }
                String published = text(entry, ATOM, "published");
                String updated = text(entry, ATOM, "updated");
                OpenAlexCandidate provider = candidates.stream().filter(c -> id.equals(c.arxivId())).findFirst().orElse(null);
                papers.put(id, new PaperMetadata(id, provider == null ? "" : provider.openAlexId(),
                        text(entry, ATOM, "title").replaceAll("\\s+", " ").trim(),
                        text(entry, ATOM, "summary").replaceAll("\\s+", " ").trim(), authors, categories,
                        parseInstant(published), parseInstant(updated)));
            }
            return papers;
        } catch (Exception ex) {
            if (ex instanceof IllegalStateException state) throw state;
            throw new IllegalStateException("Could not parse arXiv metadata.", ex);
        }
    }

    private static String text(Element parent, String namespace, String name) {
        NodeList nodes = parent.getElementsByTagNameNS(namespace, name);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent().trim();
    }

    private static String childText(Element parent, String namespace, String name) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element element && namespace.equals(element.getNamespaceURI()) && name.equals(element.getLocalName())) return element.getTextContent().trim();
        }
        return "";
    }

    private static Instant parseInstant(String value) {
        return value.isBlank() ? null : Instant.parse(value);
    }
}
