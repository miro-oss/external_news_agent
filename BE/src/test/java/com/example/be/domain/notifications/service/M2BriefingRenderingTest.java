package com.example.be.domain.notifications.service;

import com.example.be.domain.analysis.agent.dto.AgentReportInsightResponse.Overview;
import com.example.be.domain.analysis.agent.dto.AgentReportInsightResponse.WatchItem;
import com.example.be.domain.analysis.entity.Audience;
import com.example.be.domain.analysis.entity.Finding;
import com.example.be.domain.analysis.repository.FindingRepository;
import com.example.be.domain.analysis.relevance.TopicRelevanceTestSupport;
import com.example.be.domain.collection.entity.Article;
import com.example.be.domain.notifications.entity.ChannelType;
import com.example.be.domain.notifications.entity.NotificationChannel;
import com.example.be.domain.reports.briefing.ReportBriefing;
import com.example.be.domain.reports.dart.ReportDartService;
import com.example.be.domain.reports.entity.NewsReport;
import com.example.be.domain.reports.entity.ReportContent;
import com.example.be.domain.reports.insight.ReportInsightDTO;
import com.example.be.domain.reports.service.ReportEventFeedbackProjection;
import com.example.be.domain.reports.service.ReportReadingContent;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.jsoup.Jsoup;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class M2BriefingRenderingTest {
    private final NewsReport report = NewsReport.builder().id(17L).title("AI 인프라 · 핵심 브리핑").build();
    private final ReportPdfRenderer pdf = new ReportPdfRenderer(mock(ReportDartService.class));
    private final NotificationRenderer email = new NotificationRenderer(mock(FindingRepository.class),
            TopicRelevanceTestSupport.legacyPolicy(), mock(ReportEventFeedbackProjection.class), mock(NotificationDartSummary.class));
    private static final String LONG_TEXT = "공급사별 인증 진행 상황과 생산 준비 계획을 추가로 확인하고 있습니다. ".repeat(6)
            + "다만 공급 계약이나 실제 납품은 확정되지 않았습니다.";

    @Test
    void titleOnlyBriefKeepsLongEventTitlesAndMovesTheirProseIntoOfflineDetail() throws Exception {
        var view = view(false);
        var insight = insight();
        var brief = ReportBriefing.from(view);
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null, insight).chunks().getFirst();
        var dom = Jsoup.parse(html);
        assertEquals(1, brief.items().size());
        assertEquals(1, brief.omittedItemCount());
        assertTrue(html.indexOf("핵심 브리핑") < html.indexOf("관점 인사이트"));
        assertTrue(html.indexOf("관점 인사이트") < html.indexOf("주요 이슈"));
        assertFalse(dom.text().contains("계획·전망"));
        assertFalse(dom.text().contains("고객 인증이 완료되고 투자가 집행되는 경우"));
        assertFalse(dom.text().contains("계약 공시가 확인되면 공급 일정을 다시 검토"));
        assertFalse(html.contains("원문: 「"));
        assertFalse(html.contains("공급사별 인증 진행 상황"));
        assertFalse(html.contains("자유 서술 헤드라인"));
        var titleBox = dom.selectFirst("td[bgcolor='#e8f3ff']");
        assertNotNull(titleBox);
        assertEquals(List.of("1. 후속 생산 계획 발표", "2. 공급 준비 현황"), titleBox.select("h3").eachText());
        assertTrue(titleBox.select("p").isEmpty());
        assertFalse(titleBox.text().contains("다음 확인점"));
        assertFalse(titleBox.text().contains("상세 안내"));

        var rendered = pdf.renderDetailed(report, view, insight);
        try (var document = Loader.loadPDF(rendered.bytes())) {
            String text = new PDFTextStripper().getText(document);
            String normalized = text.replaceAll("\\s", "");
            assertTrue(normalized.contains(LONG_TEXT.replaceAll("\\s", "")));
            assertTrue(text.indexOf("핵심 브리핑") < text.indexOf("중요 이벤트"));
            assertTrue(text.indexOf("관점 한눈에") < text.indexOf("중요 이벤트"));
            assertFalse(text.contains("원문: 「"));
            assertFalse(text.contains("리포트 관점 분석"));
            assertFalse(text.contains("핵심 요약"));
            assertFalse(text.contains("원문에서 확인한 내용"));
            assertFalse(text.contains("해석의 조건"));
            assertFalse(text.contains("판단 기준"));
            assertFalse(text.contains("관점 분석 자세히 보기"));
            var destinations = document.getDocumentCatalog().getNames().getDests().getNames();
            assertTrue(destinations.keySet().containsAll(Set.of("summary", "report-detail")));
            Path directory = Path.of("build/reports/notifications/m2");
            Files.createDirectories(directory);
            Files.write(directory.resolve("briefing.pdf"), rendered.bytes());
            Files.writeString(directory.resolve("briefing-email.html"), html);
            var renderer = new PDFRenderer(document);
            for (int page = 0; page < document.getNumberOfPages(); page++)
                ImageIO.write(renderer.renderImageWithDPI(page, 110), "png", directory.resolve("briefing-" + (page + 1) + ".png").toFile());
        }
    }

    @Test
    void collectionTotalsAppearInMailAndPdfIndependentlyOfKeywordOrCoverageSnapshots() throws Exception {
        var statistics = mock(NotificationArticleStatistics.class);
        org.mockito.Mockito.when(statistics.summary(report)).thenReturn("수집 기사 128건 · 신규 96건 · 기존 32건");
        email.setArticleStatistics(statistics);
        pdf.setArticleStatistics(statistics);
        var view = view(false);
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null).chunks().getFirst();
        assertTrue(Jsoup.parse(html).text().contains("수집 기사 128건 · 신규 96건 · 기존 32건"));
        assertFalse(html.contains("키워드로 보는 이슈"));
        try (var document = Loader.loadPDF(pdf.render(report, view, null))) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("수집 기사 128건 · 신규 96건 · 기존 32건"));
            assertFalse(text.contains("키워드로 보는 이슈"));
        }
    }

    @Test
    void emailKeepsThreeBriefingTitlesWhilePdfRetainsEventAndWatchDetails() throws Exception {
        var findings = java.util.stream.LongStream.rangeClosed(11, 15).mapToObj(this::finding).toList();
        var events = findings.stream().map(finding -> new ReportContent.ImportantEvent(
                "핵심 사건 " + finding.getId(), "사건의 확인된 요약 " + finding.getId(),
                "추가 의미 " + finding.getId(), List.of(finding.getId()))).toList();
        var content = new ReportContent(List.of(), events, List.of(
                new ReportContent.WatchItem("첫 확인점", "먼저 확인할 조건", List.of(11L)),
                new ReportContent.WatchItem("추가 확인점", "추가로 확인할 조건", List.of(12L))), List.of());
        var view = new ReportEventFeedbackProjection.View(findings, new ReportReadingContent("", content), false);
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null).chunks().getFirst();
        String text = Jsoup.parse(html).text();
        assertTrue(text.contains("핵심 사건 11"));
        assertTrue(text.contains("핵심 사건 12"));
        assertFalse(text.contains("먼저 확인할 조건"));
        assertTrue(text.contains("핵심 사건 13"));
        assertFalse(text.contains("핵심 사건 14"));
        assertFalse(text.contains("추가로 확인할 조건"));
        assertFalse(text.contains("추가 의미"));
        assertFalse(text.contains("나머지 4개 항목은 첨부 PDF"));
        assertTrue(text.length() < 1100);
        try (var document = Loader.loadPDF(pdf.render(report, view, null))) {
            String full = new PDFTextStripper().getText(document);
            assertTrue(full.contains("핵심 사건 15"));
            assertTrue(full.contains("추가로 확인할 조건"));
            assertTrue(full.contains("추가 의미 15"));
        }
    }

    @Test
    void savedThirdRiemannBriefingAppearsInEmailAndPdfBeforeTokenCostDetail() throws Exception {
        var titles = List.of("피지컬AI 앞세워 자립 나선 NC AI",
                "Formally verifying agent-written full-stack web apps with PDD Kit",
                "수학의 종말…167년 난제 '리만가설' 푼 클로드", "토큰값 반값인데 AI 청구서는 더 커졌다");
        var findings = java.util.stream.LongStream.rangeClosed(11, 14).mapToObj(this::finding).toList();
        var events = java.util.stream.IntStream.range(0, titles.size()).mapToObj(index ->
                new ReportContent.ImportantEvent(titles.get(index), "저장된 기사 요약 " + index, "", List.of(11L + index))).toList();
        var content = new ReportContent(List.of(), events, List.of(), List.of());
        var view = new ReportEventFeedbackProjection.View(findings, new ReportReadingContent("", content), false);
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null).chunks().getFirst();
        var dom = Jsoup.parse(html);

        assertEquals(List.of("1. " + titles.get(0), "2. " + titles.get(1), "3. " + titles.get(2)),
                dom.select("td[bgcolor='#e8f3ff'] h3").eachText());
        assertEquals(titles.subList(0, 3), dom.select("td[bgcolor='#f9fafb'] h2").eachText());
        assertTrue(dom.text().contains("저장된 기사 요약 2"));
        assertFalse(dom.text().contains("저장된 기사 요약 3"));
        try (var document = Loader.loadPDF(pdf.render(report, view, null))) {
            var firstPage = new PDFTextStripper();
            firstPage.setEndPage(1);
            String first = firstPage.getText(document).replaceAll("\\s", "");
            var normalized = titles.stream().map(title -> title.replaceAll("\\s", "")).toList();
            assertTrue(first.contains("1." + normalized.get(0)));
            assertTrue(first.contains("2." + normalized.get(1)));
            assertTrue(first.contains("3." + normalized.get(2)));
            assertTrue(first.indexOf(normalized.get(0)) < first.indexOf(normalized.get(1)));
            assertTrue(first.indexOf(normalized.get(1)) < first.indexOf(normalized.get(2)));
            assertFalse(first.contains(normalized.get(3)));
            var detail = new PDFTextStripper();
            detail.setStartPage(2);
            String detailText = detail.getText(document).replaceAll("\\s", "");
            assertTrue(detailText.contains(normalized.get(2)));
            assertTrue(detailText.contains(normalized.get(3)), "The displaced story remains in detailed events");
        }
        var excludedView = view.suppress(report, Set.of(13L));
        assertEquals(List.of(titles.get(0), titles.get(1), titles.get(3)),
                NotificationBriefingSection.reportTitles(excludedView), "Three slots must not restore excluded evidence");
        var filtered = Jsoup.parse(email.render(report, channel(ChannelType.EMAIL, 3500), excludedView, null)
                .chunks().getFirst());
        assertEquals(NotificationBriefingSection.reportTitles(excludedView),
                filtered.select("td[bgcolor='#f9fafb'] h2").eachText());
        assertFalse(filtered.text().contains("저장된 기사 요약 2"));
        assertSame(content, view.readingContent().structuredContent());
    }

    @Test
    void emailKeepsThreeMatchingDetailsWhenLongAndDuplicateHeadlinesPrecedeTheThirdIssue() {
        var content = new ReportContent(List.of(), List.of(
                new ReportContent.ImportantEvent("긴".repeat(101), "긴 제목의 요약", "", List.of(11L)),
                new ReportContent.ImportantEvent("연구 &amp; 개발", "첫 번째 내용", "", List.of(12L)),
                new ReportContent.ImportantEvent("연구 & 개발", "중복 제목의 내용", "", List.of(13L)),
                new ReportContent.ImportantEvent("생산 계획", "두 번째 내용", "", List.of(14L)),
                new ReportContent.ImportantEvent("신규 설비", "세 번째 내용", "", List.of(15L))),
                List.of(), List.of());
        var findings = java.util.stream.LongStream.rangeClosed(11, 15).mapToObj(this::finding).toList();
        var view = new ReportEventFeedbackProjection.View(findings, new ReportReadingContent("", content), false);
        var body = Jsoup.parse(email.render(report, channel(ChannelType.EMAIL, 3500), view, null).chunks().getFirst());
        var cards = body.select("td[bgcolor='#f9fafb']");
        assertEquals(List.of("연구 & 개발", "생산 계획", "신규 설비"), cards.select("h2").eachText());
        assertTrue(cards.first().text().contains("첫 번째 내용"));
        assertTrue(cards.last().text().contains("세 번째 내용"));
        assertFalse(body.text().contains("중복 제목의 내용"));
        assertFalse(body.text().contains("긴 제목의 요약"));
    }

    @Test
    void legacyArticleTitleFallbackAlsoStopsAtThreeAndHonorsEvidenceExclusions() {
        var findings = java.util.stream.LongStream.rangeClosed(11, 15).mapToObj(id -> finding(id, "기사 " + id)).toList();
        var view = new ReportEventFeedbackProjection.View(findings, new ReportReadingContent("legacy", null),
                true, Set.of(12L));
        assertEquals(List.of(findings.get(0).getArticle().getTitle(), findings.get(2).getArticle().getTitle(),
                findings.get(3).getArticle().getTitle()), NotificationBriefingSection.reportTitles(view));
    }

    @Test
    void rejectedEvidenceCannotReappearInBriefOrFullAnalysisAcrossChannels() throws Exception {
        var view = view(true);
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null, insight()).chunks().getFirst();
        assertFalse(html.contains("고객 인증"));
        assertFalse(html.contains("설비 준비 일정"));
        assertFalse(html.contains("계약 공시가"));
        try (var document = Loader.loadPDF(pdf.render(report, view, insight()))) {
            String text = new PDFTextStripper().getText(document);
            assertFalse(text.contains("고객 인증"));
            assertFalse(text.contains("설비 준비 일정"));
            assertFalse(text.contains("계약 공시가"));
        }
    }

    @Test
    void titleOnlyProjectionRejectsMixedOrExcludedEvidenceEvenWhenFindingRemainsVisible() {
        var content = new ReportContent(List.of(), List.of(
                new ReportContent.ImportantEvent("혼합 근거 제목", "요약", "", List.of(11L, 12L)),
                new ReportContent.ImportantEvent("제외된 제목", "요약", "", List.of(11L)),
                new ReportContent.ImportantEvent("허용 제목", LONG_TEXT, "", List.of(12L))), List.of(), List.of());
        var view = new ReportEventFeedbackProjection.View(List.of(finding(11), finding(12)),
                new ReportReadingContent("", content), true, Set.of(11L));

        assertEquals(List.of("허용 제목"), NotificationBriefingSection.reportTitles(view));
    }

    @Test
    void deliveryNormalizesLegacyTitlesBeforeLengthSelectionAndDeduplicationWithoutParsingMarkup() throws Exception {
        String decoded = "\"".repeat(12) + " 연구 & 개발";
        String encoded = "**[" + "&amp;quot;".repeat(12) + " 연구 &amp;amp; 개발](https://example.com/research)**";
        String encodedMarkup = "확인 &amp;lt;script&amp;gt;alert(1)&amp;lt;/script&amp;gt;";
        String decodedMarkup = "확인 <script>alert(1)</script>";
        var content = new ReportContent(List.of(), List.of(
                new ReportContent.ImportantEvent(encoded, "확인된 내용", "", List.of(11L)),
                new ReportContent.ImportantEvent(decoded, "같은 제목의 내용", "", List.of(12L)),
                new ReportContent.ImportantEvent(encodedMarkup, "별도 내용", "", List.of(13L))), List.of(), List.of());
        var view = new ReportEventFeedbackProjection.View(List.of(finding(11), finding(12), finding(13)),
                new ReportReadingContent("", content), false);

        assertTrue(encoded.length() > 100);
        assertEquals(List.of(decoded, decodedMarkup), NotificationBriefingSection.reportTitles(view));
        assertEquals(List.of(decoded, encodedMarkup), ReportBriefing.from(view).items().stream()
                .map(ReportBriefing.Item::title).toList(), "The web reading view retains its saved text boundary");
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null).chunks().getFirst();
        var titleBox = Jsoup.parse(html).selectFirst("td[bgcolor='#e8f3ff']");
        assertNotNull(titleBox);
        assertEquals(List.of("1. " + decoded, "2. " + decodedMarkup), titleBox.select("h3").eachText());
        assertTrue(titleBox.select("script, a").isEmpty());
        assertFalse(titleBox.html().contains("&amp;quot;"));
        assertTrue(titleBox.html().contains("&lt;script&gt;"));
        try (var document = Loader.loadPDF(pdf.render(report, view, null))) {
            var stripper = new PDFTextStripper();
            stripper.setEndPage(1);
            String text = stripper.getText(document);
            assertTrue(text.contains("1. " + decoded));
            assertTrue(text.contains("2. " + decodedMarkup));
            assertFalse(text.contains("&amp;"));
        }
        assertEquals(encoded, content.importantEvents().getFirst().title());
    }

    @Test
    void deliveryNormalizesLegacyArticleFallbackAndWatchTitlesBeforeSelection() {
        String decoded = "\"".repeat(12) + " 연구 & 개발";
        String encoded = "&amp;quot;".repeat(12) + " 연구 &amp;amp; 개발";
        var legacyFindings = List.of(finding(11, encoded), finding(12, decoded), finding(13, "다음 제목"));
        var legacyView = new ReportEventFeedbackProjection.View(legacyFindings, new ReportReadingContent("", null), false);
        assertEquals(List.of(decoded, "다음 제목"), NotificationBriefingSection.reportTitles(legacyView));

        var content = new ReportContent(List.of(), List.of(), List.of(
                new ReportContent.WatchItem(encoded, "아직 확인되지 않음", List.of(11L)),
                new ReportContent.WatchItem(decoded, "같은 확인점", List.of(12L)),
                new ReportContent.WatchItem("가".repeat(93), "접두사를 더하면 100자를 초과", List.of(13L)),
                new ReportContent.WatchItem("별도 확인점", "아직 확인되지 않음", List.of(14L))), List.of());
        var view = new ReportEventFeedbackProjection.View(List.of(finding(11), finding(12), finding(13), finding(14)),
                new ReportReadingContent("", content), false);
        assertEquals(List.of("후속 확인 · " + decoded, "후속 확인 · 별도 확인점"), NotificationBriefingSection.reportTitles(view));
        assertEquals(encoded, content.watchItems().getFirst().topic());
    }

    @Test
    void emptyShortBriefDoesNotClaimThereIsNoContentWhenLongOrSharedEvidenceEventStillRenders() throws Exception {
        for (boolean sharedEvidence : List.of(false, true)) {
            String title = sharedEvidence ? "공유 근거가 남은 정상 사건" : "긴 제목 ".repeat(21);
            var content = new ReportContent(List.of(), List.of(new ReportContent.ImportantEvent(
                    title, "본문에 남아 있는 정상 내용", "", List.of(11L))), List.of(), List.of());
            var view = new ReportEventFeedbackProjection.View(List.of(finding(11)), new ReportReadingContent("", content),
                    sharedEvidence, sharedEvidence ? Set.of(11L) : Set.of());
            assertTrue(NotificationBriefingSection.reportTitles(view).isEmpty());
            String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null).chunks().getFirst();
            var dom = Jsoup.parse(html);
            assertTrue(dom.text().contains("본문에 남아 있는 정상 내용"));
            var titleBox = dom.selectFirst("td[bgcolor='#e8f3ff']");
            assertNotNull(titleBox);
            assertTrue(titleBox.select("h3").isEmpty());
            assertTrue(titleBox.text().contains("짧게 표시할 핵심 제목이 없습니다."));
            assertFalse(dom.text().contains("이번 수집에서 새롭게 정리할 주요 내용이 없습니다."));
            try (var document = Loader.loadPDF(pdf.render(report, view, null))) {
                String text = new PDFTextStripper().getText(document);
                assertTrue(text.contains("본문에 남아 있는 정상 내용"));
                assertTrue(text.contains("짧게 표시할 핵심 제목이 없습니다."));
                assertFalse(text.contains("이번 수집에서 새롭게 정리할 주요 내용이 없습니다."));
            }
        }
    }

    @Test
    void unsupportedEventsDoNotReplaceTheGenuinelyEmptyBriefingMessage() throws Exception {
        var content = new ReportContent(List.of(), List.of(new ReportContent.ImportantEvent(
                "근거 누락 사건", "지원되지 않는 내용", "", List.of(11L, 12L))), List.of(), List.of());
        var view = new ReportEventFeedbackProjection.View(List.of(finding(11)), new ReportReadingContent("", content), false);
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null).chunks().getFirst();
        assertTrue(Jsoup.parse(html).text().contains("이번 수집에서 새롭게 정리할 주요 내용이 없습니다."));
        assertFalse(html.contains("지원되지 않는 내용"));
        try (var document = Loader.loadPDF(pdf.render(report, view, null))) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("이번 수집에서 새롭게 정리할 주요 내용이 없습니다."));
            assertFalse(text.contains("지원되지 않는 내용"));
        }
    }

    @Test
    void insightWithOnlyOmittedLongItemsShowsTheSameConciseFallbackInMailAndPdf() throws Exception {
        var original = insight();
        var longInsight = new ReportInsightDTO.AudienceInsight(Audience.EQUIPMENT_MAKER, "긴 관점", "high",
                List.of(new Overview(LONG_TEXT, List.of("11:0"), null)), List.of(), original.facts(), List.of(),
                List.of(new WatchItem("긴 관찰 항목 ".repeat(20), "확인할 지표", "판단 조건", List.of("11:0"))),
                "test", "test", null);
        var view = view(false);
        var brief = NotificationBriefingSection.insightBrief(longInsight, view);
        assertTrue(brief.overview().isEmpty());
        assertTrue(brief.watchItems().isEmpty());
        assertEquals(2, brief.omittedItemCount());
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null, longInsight).chunks().getFirst();
        assertTrue(Jsoup.parse(html).text().contains("전체 관점 분석은 보고서 화면에서 확인하세요."));
        assertFalse(html.contains("긴 관찰 항목"));
        try (var document = Loader.loadPDF(pdf.render(report, view, longInsight))) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("전체 관점 분석은 보고서 화면에서 확인하세요."));
            assertFalse(text.contains("긴 관찰 항목"));
        }
    }

    @Test
    void feedbackGapsUseSurvivingWatchTitlesInBothMailAndPdfWithoutRevivingRejectedSources() throws Exception {
        var content = new ReportContent(List.of(), List.of(
                new ReportContent.ImportantEvent("제외한 핵심 이슈", "제외된 내용입니다.", "", List.of(11L))), List.of(
                new ReportContent.WatchItem("제외 근거를 쓴 관찰", "제외됐습니다.", List.of(11L)),
                new ReportContent.WatchItem("첫 후속 시험 예정", "시험을 계획했으며 완료한 것은 아닙니다.", List.of(12L)),
                new ReportContent.WatchItem("같은 근거 반복", "중복된 관찰입니다.", List.of(12L)),
                new ReportContent.WatchItem("두 번째 결과 확인", "결과가 확인되지 않았습니다.", List.of(13L)),
                new ReportContent.WatchItem("세 번째 관찰", "추가 관찰입니다.", List.of(14L))), List.of());
        var view = new ReportEventFeedbackProjection.View(List.of(finding(12), finding(13), finding(14)),
                new ReportReadingContent("", content), true, Set.of(11L));
        String html = email.render(report, channel(ChannelType.EMAIL, 3500), view, null).chunks().getFirst();
        var titleBox = Jsoup.parse(html).selectFirst("td[bgcolor='#e8f3ff']");
        assertNotNull(titleBox);
        assertEquals(List.of("1. 후속 확인 · 첫 후속 시험 예정", "2. 후속 확인 · 두 번째 결과 확인", "3. 후속 확인 · 세 번째 관찰"), titleBox.select("h3").eachText());
        assertFalse(titleBox.text().contains("같은 근거 반복"));
        assertTrue(titleBox.text().contains("세 번째 관찰"));
        assertTrue(titleBox.select("p").isEmpty());
        try (var document = Loader.loadPDF(pdf.render(report, view, null))) {
            var stripper = new PDFTextStripper();
            stripper.setStartPage(1);
            stripper.setEndPage(1);
            String firstPage = stripper.getText(document);
            assertTrue(firstPage.contains("후속 확인 · 첫 후속 시험 예정"));
            assertTrue(firstPage.contains("후속 확인 · 두 번째 결과 확인"));
            assertFalse(firstPage.contains("같은 근거 반복"));
            assertFalse(firstPage.contains("제외한 핵심 이슈"));
            assertTrue(firstPage.contains("세 번째 관찰"));
        }
        assertEquals(1, content.importantEvents().size());
        assertEquals(5, content.watchItems().size());
    }

    @Test
    void automaticUnpreparedAudienceIsVisibleWithoutDroppingTheBaseReportOrBreakingTelegramBudget() throws Exception {
        var view = view(false);
        String notice = NotificationBriefingSection.unavailable(Audience.EQUIPMENT_MAKER);
        for (var type : ChannelType.values()) {
            String body = email.render(report, channel(type, 3500), view, null, null, Map.of(), null,
                    Audience.EQUIPMENT_MAKER).chunks().getFirst();
            assertTrue(body.contains(notice));
            assertTrue(body.contains("후속 생산 계획"));
        }
        for (int budget : List.of(12, 80, 120, 300, 600, 3500)) {
            String body = email.render(report, channel(ChannelType.TELEGRAM, budget), view, null, null,
                    Map.of(), null, Audience.EQUIPMENT_MAKER).chunks().getFirst();
            assertTrue(body.length() <= budget);
            assertFalse(body.contains("관점 분석이 준비되지 않아") && !body.contains(notice));
        }
        try (var document = Loader.loadPDF(pdf.renderDetailed(report, view, null, null,
                Audience.EQUIPMENT_MAKER).bytes())) {
            assertTrue(new PDFTextStripper().getText(document).replaceAll("\\s", "").contains(notice.replaceAll("\\s", "")));
        }
    }

    private ReportEventFeedbackProjection.View view(boolean exclude) {
        var first = new ReportContent.ImportantEvent("후속 생산 계획 발표", "회사는 내년 공급 확대 계획을 발표했습니다.",
                "실제 공급으로 이어지는 조건을 확인할 필요가 있습니다.", List.of(11L));
        var longItem = new ReportContent.ImportantEvent("공급 준비 현황", LONG_TEXT, "", List.of(12L));
        var content = new ReportContent(List.of("후속 계획과 공급 준비 상황을 확인합니다."),
                exclude ? List.of(longItem) : List.of(first, longItem), List.of(), List.of());
        return new ReportEventFeedbackProjection.View(List.of(finding(11), finding(12)),
                new ReportReadingContent("", content), exclude, exclude ? Set.of(11L) : Set.of());
    }

    private ReportInsightDTO.AudienceInsight insight() {
        return new ReportInsightDTO.AudienceInsight(Audience.EQUIPMENT_MAKER, "자유 서술 헤드라인", "high",
                List.of(new Overview("원문: 「회사는 내년 공급 확대 계획을 발표했습니다.」 해석: 설비 준비 일정 확인이 필요할 수 있습니다.",
                        List.of("11:0"), "원문: 「아직 인증이 끝나지 않았다.」 미확인 가정: 고객 인증이 완료되고 투자가 집행되는 경우")), List.of(),
                List.of(new ReportInsightDTO.Fact("11:0", "회사는 내년 공급 확대 계획을 발표했습니다.", "FORECAST", null,
                        11L, 111L, List.of(0), "grounded")), List.of(),
                List.of(new WatchItem("원문: 「공급계획 발표」 관찰 항목: 실제 공급 일정", "원문: 「공시 확인」 해석: 후속 계약 공시",
                        "원문: 「실제 계약 미정」 반증 조건: 계약 공시가 확인되면 공급 일정을 다시 검토", List.of("11:0"))),
                "test", "test", null);
    }

    private Finding finding(long id) {
        return finding(id, null);
    }

    private Finding finding(long id, String title) {
        return Finding.builder().id(id).summary("저장된 요약")
                .article(Article.builder().id(id + 100).title(title)
                        .canonicalUrl("https://example.com/article-" + id).build()).build();
    }

    private NotificationChannel channel(ChannelType type, int maximum) {
        return NotificationChannel.builder().id(1L).channelType(type).maxLength(maximum).active(true).build();
    }
}
