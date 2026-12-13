package com.example.be.domain.notifications.service;

import com.example.be.domain.analysis.entity.Audience;
import com.example.be.domain.reports.briefing.ReportBriefing;
import com.example.be.domain.reports.insight.ReportInsightBriefing;
import com.example.be.domain.reports.insight.ReportInsightDTO;
import com.example.be.domain.reports.service.ReportEventFeedbackProjection;
import org.springframework.web.util.HtmlUtils;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Short, shared reading content. Prose is selected whole by the report projection, never clipped here. */
final class NotificationBriefingSection {
    static final int ISSUE_LIMIT = 3;

    private NotificationBriefingSection() { }

    static String audience(Audience audience) {
        return switch (audience) {
            case CHIP_MAKER -> "반도체 제조사";
            case EQUIPMENT_MAKER -> "장비·소재사";
            case MARKET_INVESTOR -> "시장·투자";
            case IT_INFRA -> "IT 인프라";
        };
    }

    static String unavailable(Audience audience) {
        return audience(audience) + " 관점 분석이 준비되지 않아 기본 보고서만 전달합니다.";
    }

    static void emailInsight(StringBuilder html, ReportInsightDTO.AudienceInsight insight,
                             ReportEventFeedbackProjection.View view) {
        if (insight == null) return;
        var brief = insightBrief(insight, view);
        html.append("<section style=\"margin:24px 0\"><h2 style=\"margin:0 0 8px;color:#1b64da;font-size:16px\">")
                .append(escape("관점 인사이트 · " + audience(insight.audience())))
                .append("</h2><p style=\"color:#636c78;font-size:12px\">")
                .append(escape(NotificationInsightBrief.AI_NOTICE)).append("</p>");
        if (!brief.overview().isEmpty()) {
            label(html, "업무상 의미");
            for (var item : brief.overview()) {
                paragraph(html, item.text());
            }
        }
        if (!brief.watchItems().isEmpty()) {
            label(html, "다음 확인점");
            for (var item : brief.watchItems()) {
                paragraph(html, item.topic());
                field(html, "확인할 지표", item.indicator());
            }
        }
        if (brief.overview().isEmpty() && brief.watchItems().isEmpty())
            paragraph(html, emptyInsightMessage(brief));
        html.append("</section>");
    }

    /** Select delivery titles independently of summary length, preserving the final evidence boundary. */
    static List<ReportBriefing.Item> reportItems(ReportEventFeedbackProjection.View view) {
        return ReportBriefing.titleItems(view, ISSUE_LIMIT, NotificationRenderer::prose);
    }

    static List<String> reportTitles(ReportEventFeedbackProjection.View view) {
        return reportTitles(view, reportItems(view));
    }

    static List<String> reportTitles(ReportEventFeedbackProjection.View view, List<ReportBriefing.Item> items) {
        if (view.readingContent().structuredContent() == null) return view.findings().stream()
                .filter(finding -> !view.excludedEvidenceFindingIds().contains(finding.getId()))
                .filter(finding -> finding.getArticle() != null)
                .map(finding -> NotificationRenderer.prose(finding.getArticle().getTitle()))
                .filter(NotificationBriefingSection::shortTitle)
                .distinct().limit(ISSUE_LIMIT).toList();
        return items.stream().map(ReportBriefing.Item::title).toList();
    }

    static String emptyReportMessage(ReportEventFeedbackProjection.View view) {
        var content = view.readingContent();
        Set<Long> visible = view.findings().stream().map(finding -> finding.getId()).collect(Collectors.toSet());
        // Body cards can still use a shared source retained for another event. Headline eligibility stays stricter.
        boolean hasBody = content.structuredContent() == null
                ? content.markdownBody() != null && !content.markdownBody().isBlank()
                : content.structuredContent().importantEvents().stream().anyMatch(event ->
                        supported(event.sourceFindingIds(), visible))
                    || content.structuredContent().watchItems().stream().anyMatch(watch ->
                        supported(watch.sourceFindingIds(), visible));
        return hasBody ? "짧게 표시할 핵심 제목이 없습니다." : "이번 수집에서 새롭게 정리할 주요 내용이 없습니다.";
    }

    private static boolean supported(List<Long> refs, Set<Long> visible) {
        return refs != null && !refs.isEmpty() && refs.stream().allMatch(id -> id != null && visible.contains(id));
    }

    static String emptyInsightMessage(ReportInsightBriefing brief) {
        return brief.omittedItemCount() > 0 ? "전체 관점 분석은 보고서 화면에서 확인하세요."
                : NotificationInsightBrief.UNAVAILABLE;
    }

    private static boolean shortTitle(String value) {
        return value != null && !value.isBlank() && value.codePointCount(0, value.length()) <= 100;
    }

    /** Validate complete source-bound items before selecting delivery-only fields. */
    static ReportInsightBriefing insightBrief(ReportInsightDTO.AudienceInsight insight,
                                              ReportEventFeedbackProjection.View view) {
        var brief = ReportInsightBriefing.from(insight, view.findings(), view.excludedEvidenceFindingIds());
        var overview = brief.overview().stream().limit(1).toList();
        var watches = brief.watchItems().stream().limit(1).toList();
        return new ReportInsightBriefing(brief.version(), List.of(), overview, watches,
                brief.omittedItemCount() + brief.overview().size() - overview.size()
                        + brief.watchItems().size() - watches.size());
    }

    static void label(StringBuilder html, String value) {
        html.append("<h3 style=\"margin:20px 0 8px;color:#1b64da;font-size:13px\">").append(escape(value)).append("</h3>");
    }

    static void paragraph(StringBuilder html, String value) {
        html.append("<p style=\"margin:0 0 8px;color:#191f28;font-size:14px;line-height:1.8\">")
                .append(escape(value)).append("</p>");
    }

    static void field(StringBuilder html, String label, String value) {
        if (value == null || value.isBlank()) return;
        html.append("<p style=\"margin:0 0 12px;color:#636c78;font-size:12px;line-height:1.7\"><strong>")
                .append(escape(label)).append("</strong> · ").append(escape(value)).append("</p>");
    }

    private static String escape(String value) { return HtmlUtils.htmlEscape(value == null ? "" : value, "UTF-8"); }
}
