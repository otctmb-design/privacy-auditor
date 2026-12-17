package com.tct.auditor.data;

import com.tct.auditor.core.AppInfo;
import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.BaselineDiff;
import com.tct.auditor.core.Capabilities;
import com.tct.auditor.core.Layman;
import com.tct.auditor.core.Severity;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Report export (capability 35): JSON, CSV and HTML text. PDF is in PdfReport. */
public final class Reports {
    private Reports() {}

    public static String date(long t) {
        return new SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(new Date(t));
    }

    public static String fileStamp(long t) {
        return new SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(new Date(t));
    }

    /** Most urgent first. */
    public static List<AuditFinding> sorted(List<AuditFinding> in) {
        List<AuditFinding> out = new ArrayList<AuditFinding>(in);
        Collections.sort(out, new Comparator<AuditFinding>() {
            @Override
            public int compare(AuditFinding a, AuditFinding b) {
                int s = a.severity.ordinal() - b.severity.ordinal();
                return s != 0 ? s : a.capability - b.capability;
            }
        });
        return out;
    }

    public static String json(ScanRecord scan, BaselineDiff diff) {
        try {
            JSONObject o = new JSONObject();
            o.put("app", "Privacy & Safety Auditor " + AppInfo.VERSION);
            o.put("scanId", scan.id);
            o.put("time", scan.time);
            o.put("timeText", date(scan.time));
            o.put("label", scan.label);
            o.put("scope", scan.scope);
            o.put("pretendData", scan.simulated);
            o.put("headline", Layman.headline(scan.findings));
            o.put("summary", Layman.summary(scan.findings));
            JSONArray arr = new JSONArray();
            for (AuditFinding f : sorted(scan.findings)) arr.put(f.toJson());
            o.put("findings", arr);
            if (diff != null) {
                JSONObject d = new JSONObject();
                d.put("comparedWith", diff.comparedWith);
                d.put("summary", diff.summary());
                JSONArray a = new JSONArray();
                for (AuditFinding f : diff.added) a.put(f.key);
                d.put("new", a);
                JSONArray r = new JSONArray();
                for (AuditFinding f : diff.removed) r.put(f.key);
                d.put("gone", r);
                JSONArray c = new JSONArray();
                for (AuditFinding[] p : diff.changed) c.put(p[1].key);
                d.put("changed", c);
                o.put("whatChanged", d);
            }
            return o.toString(2);
        } catch (JSONException e) {
            return "{}";
        }
    }

    static String csvCell(String s) {
        if (s == null) s = "";
        // Stop spreadsheet apps from treating a cell as a formula.
        if (s.length() > 0 && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    public static String csv(ScanRecord scan, BaselineDiff diff) {
        StringBuilder sb = new StringBuilder();
        sb.append("severity,confidence,title,what_we_saw,is_it_normal,next_step,tool,check_number,check_name,change,key,pretend_data,details\r\n");
        for (AuditFinding f : sorted(scan.findings)) {
            StringBuilder ev = new StringBuilder();
            for (Map.Entry<String, String> e : f.evidence.entrySet()) {
                if (ev.length() > 0) ev.append("; ");
                ev.append(e.getKey()).append('=').append(e.getValue());
            }
            String[] row = {f.severity.label, f.confidence.label, f.title, f.whatWeSaw, f.isItNormal, f.nextStep,
                f.utility.title, String.valueOf(f.capability), Capabilities.name(f.capability), change(diff, f), f.key,
                f.simulated ? "yes" : "no", ev.toString()};
            for (int i = 0; i < row.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(csvCell(row[i]));
            }
            sb.append("\r\n");
        }
        return sb.toString();
    }

    static String change(BaselineDiff diff, AuditFinding f) {
        if (diff == null) return "";
        for (AuditFinding a : diff.added) if (a.key.equals(f.key)) return "new";
        for (AuditFinding[] p : diff.changed) if (p[1].key.equals(f.key)) return "changed";
        return "same";
    }

    public static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '&': sb.append("&amp;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    static String hex(int color) {
        return String.format(Locale.US, "#%06X", color & 0xFFFFFF);
    }

    public static String html(ScanRecord scan, BaselineDiff diff) {
        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">")
            .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
            .append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'\">")
            .append("<title>Safety report ").append(esc(date(scan.time))).append("</title><style>")
            .append("body{font-family:system-ui,sans-serif;max-width:760px;margin:24px auto;padding:0 16px;color:#1b1b1f}")
            .append(".f{border-left:6px solid #999;background:#f6f6f8;border-radius:8px;padding:10px 14px;margin:10px 0}")
            .append(".tag{display:inline-block;font-size:12px;padding:2px 8px;border-radius:10px;background:#e4e4ea;margin-right:6px}")
            .append("details{font-size:13px;color:#444}code{font-size:12px}h1{font-size:22px}h2{font-size:18px;margin-top:28px}")
            .append("</style></head><body>");
        h.append("<h1>Privacy &amp; Safety report</h1>");
        h.append("<p>").append(esc(date(scan.time))).append(" &middot; ").append(esc(scan.label)).append("</p>");
        if (scan.simulated) h.append("<p><b>Pretend data.</b> This report was made in Demo mode.</p>");
        h.append("<h2>").append(esc(Layman.headline(scan.findings))).append("</h2>");
        h.append("<p>").append(esc(Layman.summary(scan.findings))).append("</p>");
        if (diff != null) {
            h.append("<h2>What changed</h2><p>").append(esc(diff.summary())).append("</p><ul>");
            for (AuditFinding f : diff.added) h.append("<li>New: ").append(esc(f.title)).append("</li>");
            for (AuditFinding f : diff.removed) h.append("<li>Gone: ").append(esc(f.title)).append("</li>");
            for (AuditFinding[] p : diff.changed) h.append("<li>Changed: ").append(esc(p[1].title))
                .append(" (was ").append(esc(p[0].severity.label)).append(", now ").append(esc(p[1].severity.label))
                .append(")</li>");
            h.append("</ul>");
        }
        h.append("<h2>Findings</h2>");
        for (AuditFinding f : sorted(scan.findings)) {
            h.append("<div class=\"f\" style=\"border-left-color:").append(hex(f.severity.color)).append("\">");
            h.append("<b>").append(esc(f.title)).append("</b><br>");
            h.append("<span class=\"tag\">").append(esc(f.severity.label)).append("</span>");
            h.append("<span class=\"tag\">How sure: ").append(esc(f.confidence.label)).append("</span>");
            h.append("<span class=\"tag\">").append(esc(f.utility.title)).append("</span>");
            if (f.simulated) h.append("<span class=\"tag\">Pretend data</span>");
            h.append("<p><b>What we saw:</b> ").append(esc(f.whatWeSaw)).append("</p>");
            h.append("<p><b>Is it normal?</b> ").append(esc(f.isItNormal)).append("</p>");
            h.append("<p><b>Next step:</b> ").append(esc(f.nextStep)).append("</p>");
            if (!f.evidence.isEmpty()) {
                h.append("<details><summary>Technical details</summary><ul>");
                for (Map.Entry<String, String> e : f.evidence.entrySet()) {
                    h.append("<li>").append(esc(e.getKey())).append(": <code>").append(esc(e.getValue()))
                        .append("</code></li>");
                }
                h.append("</ul></details>");
            }
            h.append("</div>");
        }
        h.append("<p style=\"font-size:12px;color:#666\">Made on this phone by Privacy &amp; Safety Auditor ")
            .append(esc(AppInfo.VERSION)).append(". Nothing was uploaded.</p></body></html>");
        return h.toString();
    }

    /** Plain lines for the PDF writer. */
    public static List<String> plainLines(ScanRecord scan, BaselineDiff diff) {
        List<String> out = new ArrayList<String>();
        out.add("#Privacy & Safety report");
        out.add(date(scan.time) + " · " + scan.label);
        if (scan.simulated) out.add("Pretend data (Demo mode).");
        out.add("");
        out.add("#" + Layman.headline(scan.findings));
        out.add(Layman.summary(scan.findings));
        if (diff != null) {
            out.add("");
            out.add("#What changed");
            out.add(diff.summary());
            for (AuditFinding f : diff.added) out.add("New: " + f.title);
            for (AuditFinding f : diff.removed) out.add("Gone: " + f.title);
            for (AuditFinding[] p : diff.changed) out.add("Changed: " + p[1].title);
        }
        out.add("");
        out.add("#Findings");
        for (AuditFinding f : sorted(scan.findings)) {
            out.add("");
            out.add("*" + f.title + (f.simulated ? " (pretend)" : ""));
            out.add(f.severity.label + " · How sure: " + f.confidence.label + " · " + f.utility.title);
            out.add("What we saw: " + f.whatWeSaw);
            out.add("Is it normal? " + f.isItNormal);
            out.add("Next step: " + f.nextStep);
        }
        out.add("");
        out.add("Made on this phone by Privacy & Safety Auditor " + AppInfo.VERSION + ". Nothing was uploaded.");
        return out;
    }

    public static Severity worst(List<AuditFinding> list) {
        Severity w = Severity.GOOD;
        for (AuditFinding f : list) if (f.severity.ordinal() < w.ordinal()) w = f.severity;
        return w;
    }
}
