package com.example.be.domain.notifications.service;

import com.example.be.domain.analysis.relevance.TopicRelevancePolicy;
import com.example.be.domain.analysis.entity.Finding;
import com.example.be.domain.analysis.entity.Audience;
import com.example.be.domain.reports.comparison.ReportChanges;
import com.example.be.domain.reports.comparison.ReportChangesQueryService;
import com.example.be.domain.analysis.repository.FindingRepository;
import com.example.be.domain.notifications.entity.ChannelType;
import com.example.be.domain.notifications.entity.NotificationChannel;
import com.example.be.domain.reports.briefing.ReportBriefing;
import com.example.be.domain.reports.entity.NewsReport;
import com.example.be.domain.reports.dto.res.ReportDartDTO.CompanyAttachment;
import com.example.be.domain.reports.coverage.ReportCoverageDTO;
import com.example.be.domain.reports.coverage.ReportCoverageService;
import com.example.be.domain.reports.keyword.ReportKeywordDTO;
import com.example.be.domain.reports.keyword.ReportKeywordService;
import com.example.be.domain.reports.entity.ReportContent;
import com.example.be.domain.reports.entity.ReportWatchItemKey;
import com.example.be.domain.reports.insight.ReportInsightDTO;
import com.example.be.domain.reports.service.ReportFindings;
import com.example.be.domain.reports.service.ReportEventFeedbackProjection;
import com.example.be.domain.reports.service.ReportReadingContent;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/** 저장된 보고서의 근거를 채널별 브리핑으로 렌더링한다. 기사 전문은 포함하지 않는다. */
@Component
public class NotificationRenderer {

    private static final int TELEGRAM_MAX_ISSUES = 3;

    // Inline styles and presentation tables keep the site's palette readable in mail clients.
    private static final String EMAIL_TABLE = "<table role=\"presentation\" width=\"100%\" border=\"0\" "
            + "cellpadding=\"0\" cellspacing=\"0\" style=\"border-collapse:collapse;border-spacing:0;"
            + "text-align:left;mso-table-lspace:0pt;mso-table-rspace:0pt\"><tbody>";
    private static final String EMAIL_LINK_STYLE = " style=\"color:#1b64da;text-decoration:underline;"
            + "overflow-wrap:anywhere;word-break:break-word\"";

    private final FindingRepository findingRepository;
    private final TopicRelevancePolicy relevancePolicy;
    private final ReportEventFeedbackProjection feedbackProjection;
    private final NotificationDartSummary dartSummary;
    private ReportCoverageService coverageService;
    @org.springframework.beans.factory.annotation.Autowired
    public void setCoverageService(ReportCoverageService coverageService) { this.coverageService = coverageService; }
    private NotificationArticleStatistics articleStatistics;
    @org.springframework.beans.factory.annotation.Autowired
    public void setArticleStatistics(NotificationArticleStatistics articleStatistics) { this.articleStatistics = articleStatistics; }
    private ReportKeywordService keywordService;
    @org.springframework.beans.factory.annotation.Autowired
    public void setKeywordService(ReportKeywordService keywordService) { this.keywordService = keywordService; }
    private ReportChangesQueryService changesService;
    @org.springframework.beans.factory.annotation.Autowired
    public void setChangesService(ReportChangesQueryService changesService) { this.changesService = changesService; }

    List<CompanyAttachment> projectCompanies(NewsReport report, ReportEventFeedbackProjection.View view) {
        return dartSummary.project(report, view);
    }

    ReportChanges projectChanges(NewsReport report, ReportEventFeedbackProjection.View view, boolean personalPolicyActive) {
        return changesService == null ? null : changesService.projectForDelivery(report, view, personalPolicyActive);
    }

    ReportKeywordDTO.View projectKeywords(NewsReport report, ReportEventFeedbackProjection.View view,
                                          boolean personalPolicyActive) {
        if (keywordService == null) return null;
        return personalPolicyActive ? keywordService.unavailable(report, "PERSONALIZATION_UNVERIFIED")
                : keywordService.projectForDelivery(report, view);
    }

    ReportCoverageDTO.View projectCoverage(NewsReport report, ReportEventFeedbackProjection.View view) {
        return coverageService == null ? null : coverageService.project(report, view);
    }

    public NotificationRenderer(FindingRepository findingRepository, TopicRelevancePolicy relevancePolicy,
                                ReportEventFeedbackProjection feedbackProjection, NotificationDartSummary dartSummary) {
        this.findingRepository = findingRepository;
        this.relevancePolicy = relevancePolicy;
        this.feedbackProjection = feedbackProjection;
        this.dartSummary = dartSummary;
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel) {
        return render(report, channel, (ReportInsightDTO.AudienceInsight) null);
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportInsightDTO.AudienceInsight insight) {
        ReportFindings.Visible visible = ReportFindings.loadVisible(report, findingRepository, relevancePolicy);
        var view = feedbackProjection.projectForDelivery(report, visible, feedbackProjection.reviews(report.getId()));
        return render(report, channel, view, null, insight);
    }

    /** Personalization is already evaluated and persisted; rendering never calls the agent. */
    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportEventFeedbackProjection.View view, String feedbackUrl) {
        return render(report, channel, view, feedbackUrl, null);
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportEventFeedbackProjection.View view, String feedbackUrl,
                                       ReportInsightDTO.AudienceInsight insight) {
        return render(report, channel, view, feedbackUrl, insight, Map.of());
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportEventFeedbackProjection.View view, String feedbackUrl,
                                       ReportInsightDTO.AudienceInsight insight, Map<String, Integer> companyPages) {
        return render(report, channel, view, feedbackUrl, insight, companyPages,
                channel.getChannelType() == ChannelType.EMAIL ? projectCoverage(report, view) : null);
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportEventFeedbackProjection.View view, String feedbackUrl,
                                       ReportInsightDTO.AudienceInsight insight, Map<String, Integer> companyPages,
                                       ReportCoverageDTO.View coverage) {
        return render(report, channel, view, feedbackUrl, insight, companyPages, coverage, null);
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportEventFeedbackProjection.View view, String feedbackUrl,
                                       ReportInsightDTO.AudienceInsight insight, Map<String, Integer> companyPages,
                                       ReportCoverageDTO.View coverage, Audience unavailableAudience) {
        return render(report, channel, view, feedbackUrl, insight, companyPages, coverage, unavailableAudience,
                channel.getChannelType() == ChannelType.EMAIL ? projectKeywords(report, view, false) : null);
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportEventFeedbackProjection.View view, String feedbackUrl,
                                       ReportInsightDTO.AudienceInsight insight, Map<String, Integer> companyPages,
                                       ReportCoverageDTO.View coverage, Audience unavailableAudience,
                                       ReportKeywordDTO.View keywords) {
        return render(report, channel, view, feedbackUrl, insight, companyPages, coverage, unavailableAudience, keywords,
                channel.getChannelType() == ChannelType.EMAIL ? projectChanges(report, view, false) : null);
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportEventFeedbackProjection.View view, String feedbackUrl,
                                       ReportInsightDTO.AudienceInsight insight, Map<String, Integer> companyPages,
                                       ReportCoverageDTO.View coverage, Audience unavailableAudience,
                                       ReportKeywordDTO.View keywords, ReportChanges changes) {
        return render(report, channel, view, feedbackUrl, insight, companyPages, coverage, unavailableAudience,
                keywords, changes, channel.getChannelType() == ChannelType.EMAIL ? projectCompanies(report, view) : List.of());
    }

    public RenderedNotification render(NewsReport report, NotificationChannel channel,
                                       ReportEventFeedbackProjection.View view, String feedbackUrl,
                                       ReportInsightDTO.AudienceInsight insight, Map<String, Integer> companyPages,
                                       ReportCoverageDTO.View coverage, Audience unavailableAudience,
                                       ReportKeywordDTO.View keywords, ReportChanges changes, List<CompanyAttachment> companies) {
        List<Finding> findings = view.findings();
        ReportReadingContent content = view.readingContent();
        NotificationInsightBrief brief = NotificationInsightBrief.from(insight, findings, view.excludedEvidenceFindingIds());
        String link = safeUrl(feedbackUrl) ? "<a href=\"" + attribute(feedbackUrl)
                + "\">이슈 피드백 · 내 수신 기준</a>" : "";
        if (channel.getChannelType() == ChannelType.EMAIL) {
            var visibleCompanies = NotificationCompanyVisibility.visible(report, view, companies);
            RenderedNotification rendered = renderEmail(report, view, insight, companyPages, coverage, unavailableAudience, keywords, changes, visibleCompanies);
            if (link.isEmpty()) return rendered;
            String footer = "<p style=\"margin:24px 0;color:#636c78;font-size:13px\">" + link
                    + "<br>이 링크는 수신자 전용입니다.</p>";
            return new RenderedNotification(rendered.subject(), rendered.parseMode(),
                    rendered.chunks().stream().map(body -> body.replace("<!-- feedback-footer -->", footer)).toList());
        }
        String footer = link.isEmpty() ? "" : "\n\n" + link;
        if (footer.length() + 80 >= channel.getMaxLength()) footer = "";
        String notice = unavailableAudience == null ? "" : "\n\n" + escape(NotificationBriefingSection.unavailable(unavailableAudience));
        if (footer.length() + notice.length() + 80 > channel.getMaxLength()) {
            footer = "";
            if (notice.length() + 80 > channel.getMaxLength()) notice = "";
        }
        footer = notice + footer;
        int available = channel.getMaxLength() - footer.length();
        String insightBlock = telegramInsight(brief, Math.max(0, Math.min(1200, available / 2)));
        RenderedNotification rendered = renderTelegram(report, findings, content, available - insightBlock.length());
        return new RenderedNotification(rendered.subject(), rendered.parseMode(),
                List.of(rendered.chunks().getFirst() + insightBlock + footer));
    }

    public RenderedNotification renderBreakingAlert(String issueTitle,
                                                     String message,
                                                     NotificationChannel channel) {
        if (channel.getChannelType() == ChannelType.EMAIL) {
            String subject = "[속보 후속] " + singleLine(issueTitle);
            StringBuilder html = emailStart("속보 후속");
            html.append("<p style=\"margin:0;color:#4e5968;font-size:15px;line-height:1.8\">")
                    .append(escape(message)).append("</p>");
            return new RenderedNotification(subject, null, List.of(emailEnd(html)));
        }
        String body = "<b>속보 후속</b>\n" + escape(message);
        if (body.length() > channel.getMaxLength()) {
            body = shortTelegramBlock(body, channel.getMaxLength());
        }
        return new RenderedNotification(null, "HTML", List.of(body));
    }

    private RenderedNotification renderEmail(NewsReport report, ReportEventFeedbackProjection.View view,
                                             ReportInsightDTO.AudienceInsight insight, Map<String, Integer> companyPages,
                                             ReportCoverageDTO.View coverage, Audience unavailableAudience,
                                             ReportKeywordDTO.View keywords, ReportChanges changes, List<CompanyAttachment> companies) {
        List<Finding> findings = view.findings();
        ReportReadingContent content = view.readingContent();
        String subject = "[뉴스 보고서] " + singleLine(normalize(report.getTitle()));
        StringBuilder html = emailStart(report.getTitle());
        if (articleStatistics != null) NotificationBriefingSection.field(html, "기사 수집", articleStatistics.summary(report));
        html.append("<p style=\"margin:0 0 16px;color:#636c78;font-size:12px\">보도량: ")
                .append(escape(coverage == null ? ReportCoverageService.periodLabel(report) : coverage.periodLabel()))
                .append(" · 매체 수는 원문 사이트 기준입니다.</p>");
        var briefing = NotificationBriefingSection.reportItems(view);
        appendEmailBriefing(html, view, NotificationBriefingSection.reportTitles(view, briefing));
        if (unavailableAudience != null)
            NotificationBriefingSection.field(html, "관점 준비 상태", NotificationBriefingSection.unavailable(unavailableAudience));
        NotificationBriefingSection.emailInsight(html, insight, view);
        List<NewsCard> cards = emailCards(report, content, findings, briefing);
        for (int i = 0; i < cards.size(); i++) {
            NewsCard card = cards.get(i);
            html.append(EMAIL_TABLE).append("<tr><td height=\"20\" style=\"height:20px;font-size:0;line-height:0\"></td></tr>"
                            + "<tr><td class=\"email-card\" bgcolor=\"#f9fafb\" "
                            + "style=\"padding:24px;background:#f9fafb;border-radius:16px\">"
                            + "<p style=\"margin:0 0 12px;color:#1b64da;font-size:12px;font-weight:700\">"
                            + "<span style=\"display:inline-block;padding:4px 10px;background:#e8f3ff;border-radius:8px\">주요 이슈 ")
                    .append(i + 1).append("</span></p><h2 style=\"margin:0 0 20px;color:#191f28;"
                            + "font-size:21px;font-weight:700;line-height:1.45;letter-spacing:-0.5px\">")
                    .append(escape(limit(card.title(), 180)))
                    .append("</h2>");
            var counts = coverage == null ? ReportCoverageDTO.unavailable(card.sourceFindingIds())
                    : coverage.forSources(card.sourceFindingIds());
            html.append("<p style=\"margin:-12px 0 16px;color:#636c78;font-size:12px;line-height:1.7\">")
                    .append(escape(NotificationCoverage.label(counts))).append("</p>");
            if (card.summary().codePointCount(0, card.summary().length()) <= 180)
                NotificationBriefingSection.paragraph(html, card.summary());
            else
                NotificationBriefingSection.field(html, "상세 안내", "긴 요약과 후속 확인 내용은 첨부 PDF에서 확인하세요.");
            appendRepresentativeArticles(html, counts);
            appendCardSources(html, card.urls(), true);
            html.append("</td></tr></tbody></table>");
        }
        if (cards.isEmpty()) appendSources(html, findings, true);
        // Keep issue cards first even in mail clients that flatten native disclosures.
        NotificationChangesSection.email(html, changes);
        NotificationKeywordSection.email(html, keywords);
        appendReportLink(html, report, true);
        html.append("<!-- feedback-footer -->");
        String dartBlock = dartSummary.render(reportUrl(report), companyPages, companies);
        if (StringUtils.hasText(dartBlock)) html.append(dartBlock);
        return new RenderedNotification(subject, null, List.of(emailEnd(html)));
    }

    private void appendEmailBriefing(StringBuilder html, ReportEventFeedbackProjection.View view, List<String> titles) {
        html.append(EMAIL_TABLE).append("<tr><td class=\"email-card\" bgcolor=\"#e8f3ff\" "
                + "style=\"padding:24px;background:#e8f3ff;border-radius:16px\">"
                + "<h2 style=\"margin:0 0 12px;color:#1b64da;font-size:15px\">핵심 브리핑</h2>");
        int number = 0;
        for (String title : titles) NotificationBriefingSection.label(html, (++number) + ". " + title);
        if (titles.isEmpty()) NotificationBriefingSection.paragraph(html, NotificationBriefingSection.emptyReportMessage(view));
        html.append("</td></tr></tbody></table>");
    }

    /** An interpretation and its assumptions are indivisible; budget pressure drops whole items. */
    private String telegramInsight(NotificationInsightBrief brief, int budget) {
        if (brief == null) return "";
        String heading = "\n\n<b>" + escape(brief.label()) + "</b>\n" + escape(NotificationInsightBrief.AI_NOTICE) + "\n";
        StringBuilder result = new StringBuilder(heading);
        for (var item : brief.items()) {
            String block = "• " + escape(prose(item.text()))
                    + (StringUtils.hasText(item.assumption()) ? "\n전제: " + escape(prose(item.assumption())) : "") + "\n";
            if (result.length() + block.length() <= budget) result.append(block);
        }
        if (result.length() == heading.length()) {
            result.append(brief.items().isEmpty() ? NotificationInsightBrief.UNAVAILABLE
                    : "길이 제한으로 인사이트를 생략했습니다. 보고서에서 확인하세요.");
        }
        return result.length() <= budget ? result.toString() : "";
    }

    private StringBuilder emailStart(String title) {
        return new StringBuilder("""
                <!DOCTYPE html><html lang="ko"><head><meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <style>@media only screen and (max-width:600px){.email-content{padding:24px 20px!important}.email-card{padding:20px!important}.email-title{font-size:25px!important}}</style>
                </head><body style="margin:0;padding:0;background:#f2f4f6;color:#191f28;font-family:Pretendard,-apple-system,BlinkMacSystemFont,'Apple SD Gothic Neo','Malgun Gothic',Arial,sans-serif;line-height:1.7;-webkit-text-size-adjust:100%">
                <table role="presentation" width="100%" border="0" cellpadding="0" cellspacing="0" bgcolor="#f2f4f6" style="background:#f2f4f6"><tbody><tr><td align="center" style="padding:32px 12px">
                <!--[if mso]><table role="presentation" width="680" border="0" cellpadding="0" cellspacing="0"><tr><td><![endif]-->
                <table role="presentation" width="100%" border="0" cellpadding="0" cellspacing="0" bgcolor="#ffffff" style="width:100%;max-width:680px;table-layout:fixed;background:#ffffff;border-radius:20px;border-spacing:0;overflow-wrap:anywhere;word-break:break-word;text-align:left"><tbody>
                <tr><td class="email-content" style="padding:32px;border-top:4px solid #3182f6;border-radius:20px 20px 0 0">
                <p style="margin:0;color:#1b64da;font-size:20px;font-weight:800;letter-spacing:-0.6px">BISTelligence</p>
                <p style="margin:2px 0 28px;color:#636c78;font-size:11px;letter-spacing:0.6px">News Signal Desk</p>
                <p style="margin:0 0 10px;color:#1b64da;font-size:11px;font-weight:700;letter-spacing:1.6px">NEWS BRIEFING</p>
                <h1 class="email-title" style="margin:0 0 24px;color:#191f28;font-size:30px;font-weight:800;line-height:1.4;letter-spacing:-0.8px">
                """).append(escape(title)).append("</h1>");
    }

    private String emailEnd(StringBuilder html) {
        return html.append("""
                </td></tr></tbody></table>
                <!--[if mso]></td></tr></table><![endif]-->
                <p style="margin:20px 0 0;color:#636c78;font-size:12px;line-height:1.6">BISTelligence · News Signal Desk</p>
                </td></tr></tbody></table></body></html>
                """).toString();
    }

    private RenderedNotification renderTelegram(NewsReport report, List<Finding> findings,
                                                 ReportReadingContent content, int maxLength) {
        List<NewsCard> cards = cards(content, findings, TELEGRAM_MAX_ISSUES);
        // Fit whole cards and links first. Shorten prose before discarding lower-priority cards.
        for (int count = cards.size(); count > 0; count--) {
            for (int summaryLimit : new int[]{480, 320, 200, 120}) {
                String body = telegramCards(report, cards.subList(0, count), cards.size(), summaryLimit, true, 2);
                if (body.length() <= maxLength) return new RenderedNotification(null, "HTML", List.of(body));
            }
            String body = telegramCards(report, cards.subList(0, count), cards.size(), 120, false, 1);
            if (body.length() <= maxLength) return new RenderedNotification(null, "HTML", List.of(body));
        }
        // Very long source URLs must not replace all issue content with the legacy digest.
        for (int count = cards.size(); count > 0; count--) {
            String body = telegramCards(report, cards.subList(0, count), cards.size(), 120, false, 0);
            if (body.length() <= maxLength) return new RenderedNotification(null, "HTML", List.of(body));
        }
        StringBuilder body = new StringBuilder("<b>").append(escape(limit(normalize(report.getTitle()), 140)))
                .append("</b>\n\n");
        digest(content, findings, 280).forEach(line -> body.append("• ").append(escape(line)).append("\n"));
        appendReportLink(body, report, false);
        appendSources(body, findings, false);
        String rendered = body.toString();
        // A report is one concise message. Never turn a long article list into many notifications.
        if (rendered.length() > maxLength) rendered = shortTelegramBlock(rendered, maxLength);
        return new RenderedNotification(null, "HTML", List.of(rendered));
    }

    private String telegramCards(NewsReport report, List<NewsCard> cards, int total,
                                 int summaryLimit, boolean includeWatches, int sourceLimit) {
        StringBuilder body = new StringBuilder("<b>").append(escape(limit(normalize(report.getTitle()), 100)))
                .append("</b>\n");
        for (int i = 0; i < cards.size(); i++) {
            NewsCard card = cards.get(i);
            body.append("\n<b>").append(i + 1).append(". ").append(escape(limit(card.title(), 90)))
                    .append("</b>\n").append(escape(limit(card.summary(), summaryLimit))).append("\n");
            if (includeWatches) {
                card.watches().forEach(watch -> body.append("확인할 점: ")
                        .append(escape(limit(watch, summaryLimit / 2))).append("\n"));
            }
            appendCardSources(body, card.urls().stream().limit(sourceLimit).toList(), false);
        }
        if (cards.size() < total) body.append("\n길이 제한으로 주요 이슈 ").append(cards.size())
                .append("건을 표시합니다.\n");
        appendReportLink(body, report, false);
        return body.toString();
    }

    private List<NewsCard> cards(ReportReadingContent content, List<Finding> findings, int maxCards) {
        return cards(content, findings, events -> events.stream().limit(maxCards).toList());
    }

    /** Keep the short default digest and every explicit selection that survived final delivery exclusions. */
    private List<NewsCard> emailCards(NewsReport report, ReportReadingContent content, List<Finding> findings,
                                      List<ReportBriefing.Item> briefing) {
        return cards(content, findings, events -> {
            var selected = new ArrayList<ReportContent.ImportantEvent>();
            for (var item : briefing) {
                // A follow-up can fill a headline slot but does not itself authorize an issue card.
                events.stream().filter(event -> event.sourceFindingIds().equals(item.sourceFindingIds())
                                && event.summaryKo().equals(item.summary()) && prose(event.title()).equals(item.title()))
                        .findFirst().ifPresent(selected::add);
            }
            // Long headlines and events with shared evidence can still be eligible for the body.
            for (var event : events) {
                if (selected.size() >= NotificationBriefingSection.ISSUE_LIMIT) break;
                String title = prose(event.title());
                if (selected.stream().noneMatch(other -> prose(other.title()).equals(title))) selected.add(event);
            }
            if (report.getStructuredContent() == null || report.getPromotedWatchItemKeys().isEmpty()) return selected;
            var savedWatches = report.getStructuredContent().watchItems().stream()
                    .map(ReportWatchItemKey::of).collect(Collectors.toSet());
            // Match original, unnormalized title/reason/all sources; titles or source IDs alone are ambiguous.
            Map<String, ReportContent.ImportantEvent> visibleEvents = new LinkedHashMap<>();
            events.forEach(event -> visibleEvents.putIfAbsent(ReportWatchItemKey.of(new ReportContent.WatchItem(
                    event.title(), event.summaryKo(), event.sourceFindingIds())), event));
            for (String key : report.getPromotedWatchItemKeys()) {
                if (!savedWatches.contains(key)) continue;
                var event = visibleEvents.get(key);
                if (event != null && !selected.contains(event)) selected.add(event);
            }
            return selected;
        });
    }

    private List<NewsCard> cards(ReportReadingContent content, List<Finding> findings,
                                 UnaryOperator<List<ReportContent.ImportantEvent>> selection) {
        if (content.structuredContent() == null) return List.of();
        Map<Long, Finding> visible = new LinkedHashMap<>();
        findings.forEach(finding -> visible.put(finding.getId(), finding));
        ReportContent structured = content.structuredContent();
        var eligible = structured.importantEvents().stream()
                .filter(event -> StringUtils.hasText(event.title()) && StringUtils.hasText(event.summaryKo()))
                .filter(event -> supported(event.sourceFindingIds(), visible))
                .toList();
        return selection.apply(eligible).stream()
                .map(event -> new NewsCard(prose(event.title()), prose(event.summaryKo()),
                        structured.watchItems().stream()
                                .filter(watch -> supported(watch.sourceFindingIds(), visible))
                                .filter(watch -> watch.sourceFindingIds().stream().anyMatch(event.sourceFindingIds()::contains))
                                .map(watch -> watchText(watch)).filter(StringUtils::hasText).distinct().limit(2).toList(),
                        event.sourceFindingIds(), event.sourceFindingIds().stream().map(visible::get)
                                .map(finding -> finding.getArticle().getCanonicalUrl())
                                .filter(this::safeUrl).distinct().limit(2).toList()))
                .toList();
    }

    private boolean supported(List<Long> ids, Map<Long, Finding> visible) {
        return !ids.isEmpty() && ids.stream().allMatch(visible::containsKey);
    }

    private String watchText(ReportContent.WatchItem watch) {
        String topic = prose(watch.topic());
        String reason = prose(watch.reason());
        if (topic.isEmpty()) return reason;
        return reason.isEmpty() || reason.equals(topic) ? topic : topic + " — " + reason;
    }

    private void appendCardSources(StringBuilder body, List<String> urls, boolean email) {
        if (urls.isEmpty()) return;
        if (email) body.append("<p style=\"margin:20px 0 0;padding-top:16px;border-top:1px solid #e5e8eb;"
                + "color:#636c78;font-size:12px;line-height:1.8\">요약의 직접 근거<br>");
        for (int i = 0; i < urls.size(); i++) {
            if (i > 0) body.append(" · ");
            String url = urls.get(i);
            body.append("<a href=\"").append(attribute(url)).append("\"")
                    .append(email ? EMAIL_LINK_STYLE : "").append(">원문 ").append(i + 1)
                    .append(" · ").append(escape(URI.create(url).getHost())).append("</a>");
        }
        body.append(email ? "</p>" : "\n");
    }

    private void appendRepresentativeArticles(StringBuilder html, ReportCoverageDTO.EventCoverage coverage) {
        if (coverage.representativeArticles().isEmpty()) return;
        html.append("<p style=\"margin:16px 0 4px;color:#636c78;font-size:12px\">대표 보도</p>");
        for (var article : coverage.representativeArticles().stream().limit(2).toList()) {
            html.append("<p style=\"margin:4px 0;color:#636c78;font-size:12px;line-height:1.7\">");
            if (safeUrl(article.canonicalUrl())) html.append("<a href=\"").append(attribute(article.canonicalUrl()))
                    .append('"').append(EMAIL_LINK_STYLE).append('>').append(escape(article.title())).append("</a>");
            else html.append(escape(article.title()));
            html.append("<br>").append(escape(NotificationCoverage.metadata(article))).append("</p>");
        }
    }

    private record NewsCard(String title, String summary, List<String> watches, List<Long> sourceFindingIds,
                            List<String> urls) {}

    private List<String> digest(ReportReadingContent content, List<Finding> findings, int maxLength) {
        List<String> summary = new ArrayList<>();
        if (content.structuredContent() != null) {
            content.structuredContent().executiveSummary().stream()
                    .filter(StringUtils::hasText).limit(3).forEach(summary::add);
        }
        if (summary.isEmpty() && StringUtils.hasText(content.markdownBody())) {
            boolean inSummary = false;
            for (String line : content.markdownBody().split("\\R")) {
                if (line.matches("^#{1,6}\\s+.*(핵심 요약|오늘의 핵심|요약).*$")) { inSummary = true; continue; }
                if (inSummary && line.startsWith("#")) break;
                if (inSummary && StringUtils.hasText(line)) summary.add(line.replaceFirst("^[-*•]\\s*", ""));
                if (summary.size() == 3) break;
            }
        }
        if (summary.isEmpty()) findings.stream().map(Finding::getSummary)
                .filter(StringUtils::hasText).distinct().limit(3).forEach(summary::add);
        if (summary.isEmpty()) summary.add("이번 수집에서 새롭게 정리할 주요 내용이 없습니다.");
        return summary.stream().map(NotificationRenderer::prose)
                .map(line -> limit(line, maxLength)).limit(3).toList();
    }

    static String prose(String value) {
        return normalize(value).replaceAll("\\[([^]]+)]\\([^)]*\\)", "$1").replace("**", "");
    }

    @org.springframework.beans.factory.annotation.Value("${news.notifications.public-base-url:}")
    private String publicBaseUrl = "";

    private String reportUrl(NewsReport report) {
        return safeUrl(publicBaseUrl)
                ? publicBaseUrl.replaceAll("/+$", "") + "/#/reports?reportId=" + report.getId() : "";
    }

    private void appendReportLink(StringBuilder body, NewsReport report, boolean email) {
        String url = reportUrl(report);
        if (url.isEmpty()) return;
        if (email) {
            body.append(EMAIL_TABLE).append("<tr><td align=\"center\" style=\"padding:28px 0 0\">"
                            + "<table role=\"presentation\" border=\"0\" cellpadding=\"0\" cellspacing=\"0\"><tbody><tr>"
                            + "<td align=\"center\" bgcolor=\"#1b64da\" style=\"background:#1b64da;border-radius:12px;mso-padding-alt:14px 24px\">"
                            + "<a href=\"").append(attribute(url)).append("\" style=\"display:inline-block;padding:14px 24px;"
                            + "color:#ffffff;font-size:15px;font-weight:700;text-decoration:none;line-height:1.5\">"
                            + "보고서 전체 보기</a></td></tr></tbody></table></td></tr></tbody></table>");
        } else {
            body.append("\n<a href=\"").append(attribute(url)).append("\">보고서 전체 보기</a>\n");
        }
    }

    private void appendSources(StringBuilder body, List<Finding> findings, boolean email) {
        List<String> urls = findings.stream().map(f -> f.getArticle().getCanonicalUrl())
                .filter(this::safeUrl).distinct().limit(3).toList();
        if (urls.isEmpty()) return;
        body.append(email ? "<p style=\"margin:20px 0 0;color:#636c78;font-size:13px;line-height:1.8\">참고 원문: "
                : "\n참고 원문: ");
        for (int i = 0; i < urls.size(); i++) {
            if (i > 0) body.append(" · ");
            body.append("<a href=\"").append(attribute(urls.get(i))).append("\"")
                    .append(email ? EMAIL_LINK_STYLE : "").append(">자료 ").append(i + 1).append("</a>");
        }
        if (email) body.append("</p>");
    }

    static String normalize(String value) {
        String text = value == null ? "" : value;
        // Decode as text; never parse decoded text as markup. Two passes cover legacy double encoding.
        for (int i = 0; i < 2; i++) {
            String decoded = org.jsoup.parser.Parser.unescapeEntities(text, false);
            if (decoded.equals(text)) break;
            text = decoded;
        }
        return text.replaceAll("[\\r\\n]+", " ").trim();
    }

    private static String limit(String value, int max) {
        int count = value.codePointCount(0, value.length());
        return count <= max ? value : value.substring(0, value.offsetByCodePoints(0, max - 1)) + "…";
    }

    /** 정상 설정(3500)에서는 쓰이지 않으며, 비정상적으로 작은 설정에서도 태그를 자르지 않는 안전망이다. */
    private String shortTelegramBlock(String block, int maxLength) {
        String plain = block.replaceAll("<[^>]+>", "").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">");
        if (maxLength <= 0) {
            return "";
        }

        String escaped = escape(plain);
        if (escaped.length() <= maxLength) {
            return escaped;
        }

        if (maxLength == 1) {
            return "…";
        }
        int budget = maxLength - 1;
        StringBuilder shortened = new StringBuilder();
        for (int offset = 0; offset < plain.length();) {
            int codePoint = plain.codePointAt(offset);
            String token = HtmlUtils.htmlEscape(new String(Character.toChars(codePoint)), "UTF-8");
            if (shortened.length() + token.length() > budget) {
                break;
            }
            shortened.append(token);
            offset += Character.charCount(codePoint);
        }
        return shortened.append('…').toString();
    }

    private String escape(String value) {
        return HtmlUtils.htmlEscape(normalize(value), "UTF-8");
    }

    private String singleLine(String value) {
        return value == null ? "" : value.replaceAll("[\\r\\n]+", " ").trim();
    }

    private String attribute(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value.trim(), "UTF-8");
    }

    private boolean safeUrl(String value) {
        if (!StringUtils.hasText(value) || value.chars().anyMatch(character -> Character.isWhitespace(character)
                || character == '<' || character == '>')) {
            return false;
        }
        try {
            URI uri = new URI(value);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && StringUtils.hasText(uri.getHost());
        } catch (URISyntaxException exception) {
            return false;
        }
    }
}
