package com.algebra.lusql.ui;

import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.executor.Result;
import java.util.List;

/** Ishode skripte pretvara u HTML fragment. Sav tekst izveden iz podataka prolazi kroz escape(). */
public final class HtmlRenderer {

    private HtmlRenderer() {
    }

    public static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;") // mora biti prvo
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    public static String fragment(List<ScriptRunner.Outcome> outcomes) {
        if (outcomes.isEmpty()) {
            return "<p class=\"empty\">Nema naredbi.</p>\n";
        }
        StringBuilder sb = new StringBuilder();
        for (ScriptRunner.Outcome outcome : outcomes) {
            sb.append("<section class=\"result\">\n<pre class=\"stmt\">")
                    .append(escape(outcome.statement()))
                    .append("</pre>\n");
            if (outcome.result() != null) {
                appendResult(sb, outcome.result());
            } else if (outcome.plan() != null) {
                sb.append("<pre class=\"plan\">").append(escape(outcome.plan())).append("</pre>\n");
            } else {
                sb.append("<p class=\"error\">").append(escape("error: " + outcome.error())).append("</p>\n");
            }
            sb.append("</section>\n");
        }
        return sb.toString();
    }

    private static void appendResult(StringBuilder sb, Result result) {
        switch (result.kind()) {
            case ROWS -> appendTable(sb, result);
            case OK -> sb.append("<p class=\"ok\">OK</p>\n");
            case INSERTED, UPDATED, DELETED ->
                    sb.append("<p class=\"affected\">").append(escape(result.render())).append("</p>\n");
        }
    }

    private static void appendTable(StringBuilder sb, Result result) {
        sb.append("<table><thead><tr>");
        for (String column : result.columns()) {
            sb.append("<th>").append(escape(column)).append("</th>");
        }
        sb.append("</tr></thead><tbody>");
        List<Object[]> rows = result.rows();
        for (Object[] row : rows) {
            sb.append("<tr>");
            for (Object v : row) {
                if (v == null) {
                    sb.append("<td class=\"null\">NULL</td>");
                } else {
                    sb.append("<td>").append(escape(Result.cellText(v))).append("</td>");
                }
            }
            sb.append("</tr>");
        }
        sb.append("</tbody></table>\n<p class=\"rows\">")
                .append(rows.size() == 1 ? "(1 row)" : "(" + rows.size() + " rows)")
                .append("</p>\n");
    }
}
