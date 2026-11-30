-- 글로벌 경제·종합 매체의 공개 RSS 피드 7개를 추가한다.
-- Bloomberg는 RSS 제공 정보만 사용하고, BBC·Guardian은 robots 정책을 존중하며 본문을 수집한다.
-- 이미 같은 (source_kind, url_template)이 있으면 기존 운영 설정을 보존하고 건너뛴다.

INSERT INTO news_sources (source_kind, name, url_template, country, language, crawl_policy, robots_status, active_yn)
SELECT seed.source_kind,
       seed.name,
       seed.url_template,
       seed.country,
       seed.language,
       seed.crawl_policy,
       'unknown',
       'Y'
FROM (
    SELECT CAST('FEED' AS VARCHAR2(10))                                        AS source_kind,
           CAST('Bloomberg Technology' AS VARCHAR2(200))                     AS name,
           CAST('https://www.bloomberg.com/feeds/technology/news.rss' AS VARCHAR2(1000)) AS url_template,
           CAST('US' AS VARCHAR2(2))                                         AS country,
           CAST('en' AS VARCHAR2(5))                                         AS language,
           CAST('{"robotsMode":"respect","maxArticlesPerRun":30,"fullTextAllowed":false}' AS VARCHAR2(4000)) AS crawl_policy
    FROM dual
    UNION ALL SELECT 'FEED', 'Bloomberg Markets', 'https://www.bloomberg.com/feeds/markets/news.rss', 'US', 'en',
                     '{"robotsMode":"respect","maxArticlesPerRun":30,"fullTextAllowed":false}' FROM dual
    UNION ALL SELECT 'FEED', 'Bloomberg Economics', 'https://www.bloomberg.com/feeds/economics/news.rss', 'US', 'en',
                     '{"robotsMode":"respect","maxArticlesPerRun":30,"fullTextAllowed":false}' FROM dual
    UNION ALL SELECT 'FEED', 'BBC World', 'https://feeds.bbci.co.uk/news/world/rss.xml', 'GB', 'en',
                     '{"robotsMode":"respect","maxArticlesPerRun":30,"fullTextAllowed":true}' FROM dual
    UNION ALL SELECT 'FEED', 'BBC Business', 'https://feeds.bbci.co.uk/news/business/rss.xml', 'GB', 'en',
                     '{"robotsMode":"respect","maxArticlesPerRun":30,"fullTextAllowed":true}' FROM dual
    UNION ALL SELECT 'FEED', 'Guardian World', 'https://www.theguardian.com/world/rss', 'GB', 'en',
                     '{"robotsMode":"respect","maxArticlesPerRun":30,"fullTextAllowed":true}' FROM dual
    UNION ALL SELECT 'FEED', 'Guardian Business', 'https://www.theguardian.com/uk/business/rss', 'GB', 'en',
                     '{"robotsMode":"respect","maxArticlesPerRun":30,"fullTextAllowed":true}' FROM dual
) seed
WHERE NOT EXISTS (
    SELECT 1
    FROM news_sources existing
    WHERE existing.source_kind = seed.source_kind
      AND existing.url_template = seed.url_template
);
