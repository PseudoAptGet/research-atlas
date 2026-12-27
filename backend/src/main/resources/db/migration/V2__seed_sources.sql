INSERT INTO sources (source_key, name, fetch_type, fetch_config, enabled)
VALUES
    (
        'cnn-google-news', 'CNN via Google News', 'rss',
        jsonb_build_object('url', 'https://news.google.com/rss/search?q=when:24h+site:cnn.com+-intitle:sitemap+-site:cnn.com/business/calculators&hl=en-US&gl=US&ceid=US:en'),
        true
    ),
    (
        'bbc-world', 'BBC News World', 'rss',
        jsonb_build_object('url', 'https://feeds.bbci.co.uk/news/world/rss.xml'),
        true
    ),
    (
        'fox-news-world', 'Fox News World', 'rss',
        jsonb_build_object('url', 'https://moxie.foxnews.com/google-publisher/world.xml'),
        true
    ),
    (
        'arxiv-cs-ai', 'arXiv Artificial Intelligence', 'rss',
        jsonb_build_object('url', 'https://rss.arxiv.org/rss/cs.AI'),
        false
    ),
    (
        'spring-blog', 'Spring Blog', 'rss',
        jsonb_build_object('url', 'https://spring.io/blog.atom'),
        false
    ),
    (
        'python-github-releases', 'CPython GitHub Releases', 'github_releases',
        jsonb_build_object('repository', 'python/cpython', 'limit', 10),
        false
    ),
    (
        'temurin-21', 'Eclipse Temurin 21', 'adoptium_releases',
        jsonb_build_object('version', 21),
        false
    ),
    (
        'python-releases', 'Python Insider', 'rss',
        jsonb_build_object('url', 'https://blog.python.org/rss.xml'),
        false
    );
