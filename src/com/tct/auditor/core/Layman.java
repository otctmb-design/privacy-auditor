package com.tct.auditor.core;

import java.util.List;
import java.util.Map;

/** Plain-English wording: what we saw, is it normal, how sure, next step, then raw details. */
public final class Layman {
    private Layman() {}

    public static String full(AuditFinding f) {
        StringBuilder sb = new StringBuilder();
        sb.append(f.title).append(f.simulated ? "  (pretend data)" : "").append('\n');
        sb.append(f.severity.label).append(" · How sure: ").append(f.confidence.label).append('\n');
        sb.append("What we saw: ").append(f.whatWeSaw).append('\n');
        sb.append("Is it normal? ").append(f.isItNormal).append('\n');
        sb.append("Next step: ").append(f.nextStep).append('\n');
        if (!f.evidence.isEmpty()) {
            sb.append("Details: ");
            boolean first = true;
            for (Map.Entry<String, String> e : f.evidence.entrySet()) {
                if (!first) sb.append("; ");
                sb.append(e.getKey()).append(" = ").append(e.getValue());
                first = false;
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    public static int count(List<AuditFinding> list, Severity s) {
        int n = 0;
        for (AuditFinding f : list) if (f.severity == s) n++;
        return n;
    }

    /** One-line summary like "1 to act on, 3 worth checking, 12 look fine". */
    public static String summary(List<AuditFinding> list) {
        if (list.isEmpty()) return "No findings.";
        int w = count(list, Severity.WARN), c = count(list, Severity.CHECK);
        int i = count(list, Severity.INFO), g = count(list, Severity.GOOD);
        StringBuilder sb = new StringBuilder();
        if (w > 0) sb.append(w).append(" to act on");
        if (c > 0) sb.append(sb.length() > 0 ? ", " : "").append(c).append(" worth checking");
        if (i > 0) sb.append(sb.length() > 0 ? ", " : "").append(i).append(" good to know");
        if (g > 0) sb.append(sb.length() > 0 ? ", " : "").append(g).append(g == 1 ? " looks fine" : " look fine");
        return sb.toString();
    }

    /** A calm headline for a whole scan. */
    public static String headline(List<AuditFinding> list) {
        int w = count(list, Severity.WARN), c = count(list, Severity.CHECK);
        if (w > 0) return w == 1 ? "One thing needs your attention" : w + " things need your attention";
        if (c > 0) return "Nothing urgent. " + (c == 1 ? "One thing" : c + " things") + " worth a look";
        return "All clear on what was checked";
    }
}
