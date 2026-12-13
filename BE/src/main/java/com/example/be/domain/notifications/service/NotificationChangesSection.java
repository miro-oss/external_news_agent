package com.example.be.domain.notifications.service;

import com.example.be.domain.reports.comparison.ReportChanges;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/** Saved issue and keyword comparisons for the PDF attachment. */
final class NotificationChangesSection {
    private NotificationChangesSection() { }
    private static final String TITLE = "지난 보고서와 달라진 점";
    private static final String BASIS = "새로 포함은 사건의 최초 발생을 뜻하지 않습니다. 수치는 수집한 유효 이슈 기준입니다.";

    static void pdfBrief(ReportPdfLayout pdf, ReportChanges changes) throws IOException {
        if (!hasContent(changes)) return;
        pdf.reserve(140);
        pdf.section(TITLE);
        pdf.muted(periods(changes));
        if (hasIssueContent(changes)) {
            pdf.muted(counts(changes));
            for (var item : briefItems(changes)) {
                pdf.reserve(85);
                pdf.subheading(type(item.type()) + " · " + item.title());
                pdf.paragraph(item.summary());
            }
            pdf.muted(BASIS);
            pdf.internalLink("변화 비교 상세와 양쪽 근거", "changes-detail");
        }
        var keywords = changes.keywordChanges();
        if (!hasKeywordContent(keywords)) return;
        pdf.reserve(100);
        pdf.subheading("키워드 변화");
        pdf.muted(keywords.message());
        pdf.muted(denominator(keywords));
        pdf.muted("이전(회색) → 이번(파랑) · 비중 0~100% 동일 눈금");
        for (var item : keywords.items().stream().limit(3).toList()) pdf.keywordComparison(item.keyword(), amount(item),
                bounded(item.previousSharePercent()), bounded(item.currentSharePercent()));
        if (keywords.lowSample()) pdf.muted("유효 이슈가 5건 미만인 기간이 있어 작은 변화에도 비중이 크게 달라질 수 있습니다.");
    }

    static void pdfDetails(ReportPdfLayout pdf, ReportChanges changes) throws IOException {
        if (changes == null || !hasIssueContent(changes)) return;
        pdf.pageBreak();
        pdf.anchor("changes-detail");
        pdf.section("변화 비교 상세");
        pdf.internalLink("핵심 브리핑으로 돌아가기", "summary");
        pdf.muted(periods(changes));
        for (var item : visibleItems(changes)) {
            pdf.reserve(100);
            pdf.subheading(type(item.type()) + " · " + item.title());
            pdf.paragraph(item.summary());
            side(pdf, "이전 보고서", item.previous());
            side(pdf, "이번 보고서", item.current());
        }
    }

    private static void side(ReportPdfLayout pdf, String label, ReportChanges.Side side) throws IOException {
        if (side == null) { pdf.muted(label + " · 연결된 근거 없음"); return; }
        pdf.reserve(75);
        pdf.keyValue(label, side.title());
        pdf.paragraph(side.summary());
        for (var claim : side.claims()) {
            pdf.bullet(claim.text());
            for (var evidence : claim.evidence()) {
                pdf.muted("원문 근거 · " + evidence.text());
                pdf.link(evidence.articleTitle(), evidence.canonicalUrl());
            }
        }
    }

    private static List<ReportChanges.Item> briefItems(ReportChanges changes) {
        return visibleItems(changes).stream().filter(item -> item.type() != ReportChanges.Type.UNCHANGED)
                .sorted(Comparator.comparingInt(item -> switch (item.type()) {
                    case REFUTATION -> 0; case UPDATED -> 1; case NEWLY_INCLUDED -> 2; default -> 3;
                })).filter(item -> shortEnough(item.title(), 110) && shortEnough(item.summary(), 240)).limit(3).toList();
    }
    private static boolean hasContent(ReportChanges changes) {
        return changes != null && (hasIssueContent(changes) || hasKeywordContent(changes.keywordChanges()));
    }
    private static boolean hasIssueContent(ReportChanges changes) {
        return changes.status() == ReportChanges.Status.READY && !visibleItems(changes).isEmpty();
    }
    private static List<ReportChanges.Item> visibleItems(ReportChanges changes) {
        // Global comparison notes may describe these omitted items, so delivery omits those notes too.
        return changes.items().stream().filter(item -> item.type() != ReportChanges.Type.UNDETERMINED).toList();
    }
    private static boolean hasKeywordContent(ReportChanges.KeywordChanges keywords) {
        return keywords != null && keywords.status() == ReportChanges.KeywordStatus.AVAILABLE
                && !keywords.items().isEmpty();
    }
    private static boolean shortEnough(String value, int limit) { return value == null || value.codePointCount(0, value.length()) <= limit; }
    private static String type(ReportChanges.Type type) {
        return switch (type) {
            case NEWLY_INCLUDED -> "새로 포함"; case UPDATED -> "내용 업데이트"; case REFUTATION -> "반박·정정 근거";
            case UNCHANGED -> "같은 내용"; case UNDETERMINED -> "판단 보류";
        };
    }
    private static String counts(ReportChanges changes) {
        return java.util.Arrays.stream(ReportChanges.Type.values()).filter(type -> type != ReportChanges.Type.UNDETERMINED)
                .map(type -> type(type) + " " + visibleItems(changes).stream().filter(item -> item.type() == type).count() + "건")
                .collect(java.util.stream.Collectors.joining(" · "));
    }
    private static String periods(ReportChanges changes) {
        if (changes.periods() != null) return "이전 " + (changes.periods().previousLabel() == null ? "비교 자료 없음" : changes.periods().previousLabel())
                + " → 이번 " + changes.periods().currentLabel();
        return changes.baseReportDate() == null ? "비교 기준 자료를 확인하고 있습니다."
                : "이전 " + changes.baseReportDate() + " → 이번 " + changes.reportDate();
    }
    private static String denominator(ReportChanges.KeywordChanges changes) {
        return "유효 이슈 분모 · 이전 " + changes.previousDenominatorIssueCount() + "건 / 이번 "
                + changes.currentDenominatorIssueCount() + "건 · 상위 선정 전 기준";
    }
    private static String amount(ReportChanges.KeywordChange item) {
        return item.previousIssueCount() + "건 → " + item.currentIssueCount() + "건 · "
                + share(item.previousSharePercent()) + " → " + share(item.currentSharePercent())
                + " · " + (item.changePercentagePoints() == null ? "비중 차이 계산 안 함"
                : (item.changePercentagePoints() > 0 ? "+" : "") + number(item.changePercentagePoints()) + "%p")
                + (item.previousIssueCount() == 0 && item.currentIssueCount() > 0 ? " · 신규 집계" : "");
    }
    private static String share(Double value) { return value == null ? "비중 없음" : number(value) + "%"; }
    private static double bounded(Double value) { return value == null || !Double.isFinite(value) ? 0 : Math.max(0, Math.min(100, value)); }
    private static String number(double value) { return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(); }
}
