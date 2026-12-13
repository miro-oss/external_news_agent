package com.example.be.domain.notifications.service;

import com.example.be.domain.reports.keyword.ReportKeywordDTO;
import com.example.be.domain.reports.keyword.ReportKeywordSnapshot;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.stream.Collectors;

/** Keyword counts and shares for the offline PDF attachment. */
final class NotificationKeywordSection {
    private NotificationKeywordSection() { }

    private static final int DISPLAY_LIMIT = 3;
    static final String TITLE = "키워드로 보는 이슈";
    static final String BASIS = "상위 선정 전 유효 이슈 기준 · 기사 반복 횟수가 아닙니다.";
    static final String NOTE = "같은 이슈에 여러 키워드가 포함되어 비중 합이 100%를 넘을 수 있습니다.";
    static final String MATCH = "당시 등록한 포함 키워드를 원문 제목·본문에서 확인했습니다. 함께 나온 단어는 같은 이슈에서 확인한 등록 키워드입니다.";

    static void pdf(ReportPdfLayout pdf, ReportKeywordDTO.View stats) throws IOException {
        if (!hasContent(stats)) return;
        pdf.reserve(180);
        pdf.section(TITLE);
        pdf.muted(denominator(stats));
        pdf.muted(basis(stats));
        for (var item : stats.items().stream().limit(DISPLAY_LIMIT).toList())
            pdf.keywordBar(item.keyword(), amount(stats, item), bounded(item.sharePercent()),
                item.relatedKeywords().isEmpty() ? "" : related(item));
        if (omittedCount(stats) > 0) pdf.muted(displayNote(stats));
        if (!stats.items().isEmpty()) { pdf.muted(NOTE); pdf.muted(MATCH); }
    }

    private static int omittedCount(ReportKeywordDTO.View stats) {
        return stats.omittedKeywordCount() + Math.max(0, stats.items().size() - DISPLAY_LIMIT);
    }

    private static String displayNote(ReportKeywordDTO.View stats) {
        return "상위 " + Math.min(DISPLAY_LIMIT, stats.items().size()) + "개 표시 · 나머지 등록 키워드 "
                + omittedCount(stats) + "개 생략";
    }

    private static boolean hasContent(ReportKeywordDTO.View stats) {
        return stats != null && stats.status() == ReportKeywordDTO.Status.AVAILABLE
                && stats.denominatorIssueCount() != null && stats.denominatorIssueCount() > 0
                && stats.items().stream().anyMatch(item -> item.issueCount() > 0 && item.sharePercent() != null);
    }

    private static String amount(ReportKeywordDTO.View stats, ReportKeywordDTO.Item item) {
        return item.issueCount() + "건 / " + (selectedBasis(stats) ? "보고서 포함 " : "전체 ")
                + stats.denominatorIssueCount() + "건 · "
                + (item.sharePercent() == null ? "비중 계산 안 함" : number(item.sharePercent()) + "%");
    }

    private static boolean selectedBasis(ReportKeywordDTO.View stats) {
        return ReportKeywordSnapshot.selectedBasis(stats.ruleVersion());
    }

    private static String denominator(ReportKeywordDTO.View stats) {
        return (selectedBasis(stats) ? "보고서 포함 이슈 " : "유효 이슈 ")
                + stats.denominatorIssueCount() + "건 · " + stats.periodLabel();
    }

    private static String basis(ReportKeywordDTO.View stats) {
        return selectedBasis(stats) ? "이 보고서에 포함된 유효 이슈 기준입니다." : BASIS;
    }

    private static String related(ReportKeywordDTO.Item item) {
        return "함께 나온 키워드 · " + item.relatedKeywords().stream()
                .map(value -> value.keyword() + " " + value.issueCount() + "건").collect(Collectors.joining(" · "));
    }

    private static double bounded(Double value) { return value == null || !Double.isFinite(value) ? 0 : Math.max(0, Math.min(100, value)); }
    private static String number(double value) { return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(); }
}
