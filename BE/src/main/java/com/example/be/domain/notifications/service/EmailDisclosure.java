package com.example.be.domain.notifications.service;

import org.springframework.web.util.HtmlUtils;

/** Native toggles in supporting clients. The table and text remain readable if the tags are stripped. */
final class EmailDisclosure {
    private EmailDisclosure() { }

    static void start(StringBuilder html, String title) {
        html.append("<table role=\"presentation\" width=\"100%\" border=\"0\" cellpadding=\"0\" cellspacing=\"0\" "
                + "style=\"table-layout:fixed;border-collapse:separate;border-spacing:0;margin-top:12px\">"
                + "<tbody><tr><td bgcolor=\"#f8fafc\" style=\"padding:0 16px;border:1px solid #dde3eb;"
                + "background:#f8fafc;border-radius:12px;text-align:left\">"
                + "<details><summary style=\"padding:13px 0;cursor:pointer;color:#1b64da;"
                + "font-size:15px;font-weight:700;line-height:1.5\"><strong>")
                .append(HtmlUtils.htmlEscape(title, "UTF-8"))
                .append("</strong></summary><div style=\"padding:0 0 16px;border-top:1px solid #e5e8eb\">");
    }

    static void end(StringBuilder html) {
        html.append("</div></details></td></tr></tbody></table>");
    }
}
