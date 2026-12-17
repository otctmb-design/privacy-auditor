package com.tct.auditor.core;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One thing the app noticed. Plain-English fields come first; raw technical evidence is kept
 * separately and shown folded. Immutable.
 */
public final class AuditFinding {
    /** Stable id used for "what changed" matching, e.g. "wifi.open:HomeNet". Never a rotating radio address. */
    public final String key;
    /** Capability number 1..37 from the plan. */
    public final int capability;
    public final Utility utility;
    public final Severity severity;
    public final Confidence confidence;
    public final String title;
    public final String whatWeSaw;
    public final String isItNormal;
    public final String nextStep;
    public final Map<String, String> evidence;
    /** True for Demo mode data. Always shown with a "Pretend data" tag. */
    public final boolean simulated;

    public AuditFinding(String key, int capability, Utility utility, Severity severity, Confidence confidence,
                        String title, String whatWeSaw, String isItNormal, String nextStep,
                        Map<String, String> evidence, boolean simulated) {
        this.key = key;
        this.capability = capability;
        this.utility = utility;
        this.severity = severity;
        this.confidence = confidence;
        this.title = title;
        this.whatWeSaw = whatWeSaw;
        this.isItNormal = isItNormal;
        this.nextStep = nextStep;
        this.evidence = evidence == null ? Collections.<String, String>emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<String, String>(evidence));
        this.simulated = simulated;
    }

    /** Small builder so checks read clearly. */
    public static final class Builder {
        private final String key;
        private final int capability;
        private final Utility utility;
        private Severity severity = Severity.INFO;
        private Confidence confidence = Confidence.CONFIRMED;
        private String title = "", saw = "", normal = "", next = "";
        private final LinkedHashMap<String, String> evidence = new LinkedHashMap<String, String>();
        private boolean simulated;

        public Builder(String key, int capability, Utility utility) {
            this.key = key;
            this.capability = capability;
            this.utility = utility;
        }
        public Builder severity(Severity s) { severity = s; return this; }
        public Builder confidence(Confidence c) { confidence = c; return this; }
        public Builder title(String s) { title = s; return this; }
        public Builder saw(String s) { saw = s; return this; }
        public Builder normal(String s) { normal = s; return this; }
        public Builder next(String s) { next = s; return this; }
        public Builder ev(String k, Object v) { evidence.put(k, String.valueOf(v)); return this; }
        public Builder simulated(boolean b) { simulated = b; return this; }
        public AuditFinding build() {
            return new AuditFinding(key, capability, utility, severity, confidence, title, saw, normal, next,
                evidence, simulated);
        }
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("key", key);
            o.put("capability", capability);
            o.put("utility", utility.name());
            o.put("severity", severity.name());
            o.put("confidence", confidence.name());
            o.put("title", title);
            o.put("whatWeSaw", whatWeSaw);
            o.put("isItNormal", isItNormal);
            o.put("nextStep", nextStep);
            JSONObject ev = new JSONObject();
            for (Map.Entry<String, String> e : evidence.entrySet()) ev.put(e.getKey(), e.getValue());
            o.put("evidence", ev);
            o.put("simulated", simulated);
        } catch (JSONException ignored) {
        }
        return o;
    }

    public static AuditFinding fromJson(JSONObject o) {
        LinkedHashMap<String, String> ev = new LinkedHashMap<String, String>();
        JSONObject e = o.optJSONObject("evidence");
        if (e != null) {
            Iterator<String> it = e.keys();
            while (it.hasNext()) {
                String k = it.next();
                ev.put(k, e.optString(k));
            }
        }
        return new AuditFinding(o.optString("key"), o.optInt("capability"), Utility.parse(o.optString("utility")),
            Severity.parse(o.optString("severity")), Confidence.parse(o.optString("confidence")),
            o.optString("title"), o.optString("whatWeSaw"), o.optString("isItNormal"), o.optString("nextStep"),
            ev, o.optBoolean("simulated"));
    }

    /** Same meaning for "what changed": severity or the plain-English observation differ. */
    public boolean sameAs(AuditFinding other) {
        return other != null && severity == other.severity && whatWeSaw.equals(other.whatWeSaw);
    }
}
