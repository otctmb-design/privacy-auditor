package com.tct.auditor.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What's new, gone or changed between a trusted scan and the current scan. */
public final class BaselineDiff {
    public final List<AuditFinding> added;
    public final List<AuditFinding> removed;
    /** Pairs of [old, new]. */
    public final List<AuditFinding[]> changed;
    public final int unchanged;
    public final String comparedWith;

    private BaselineDiff(List<AuditFinding> added, List<AuditFinding> removed, List<AuditFinding[]> changed,
                         int unchanged, String comparedWith) {
        this.added = Collections.unmodifiableList(added);
        this.removed = Collections.unmodifiableList(removed);
        this.changed = Collections.unmodifiableList(changed);
        this.unchanged = unchanged;
        this.comparedWith = comparedWith;
    }

    /** Matches findings by key only (never by rotating radio addresses). */
    public static BaselineDiff compute(List<AuditFinding> baseline, List<AuditFinding> now, String comparedWith) {
        Map<String, AuditFinding> old = new LinkedHashMap<String, AuditFinding>();
        for (AuditFinding f : baseline) old.put(f.key, f);
        Map<String, AuditFinding> cur = new LinkedHashMap<String, AuditFinding>();
        for (AuditFinding f : now) cur.put(f.key, f);

        List<AuditFinding> added = new ArrayList<AuditFinding>();
        List<AuditFinding[]> changed = new ArrayList<AuditFinding[]>();
        int same = 0;
        for (AuditFinding n : cur.values()) {
            AuditFinding o = old.get(n.key);
            if (o == null) added.add(n);
            else if (!o.sameAs(n)) changed.add(new AuditFinding[]{o, n});
            else same++;
        }
        List<AuditFinding> removed = new ArrayList<AuditFinding>();
        for (AuditFinding o : old.values()) if (!cur.containsKey(o.key)) removed.add(o);
        return new BaselineDiff(added, removed, changed, same, comparedWith);
    }

    public boolean isEmpty() {
        return added.isEmpty() && removed.isEmpty() && changed.isEmpty();
    }

    public String summary() {
        if (isEmpty()) return "Nothing changed since " + comparedWith + ".";
        return added.size() + " new, " + removed.size() + " gone, " + changed.size() + " changed since " + comparedWith + ".";
    }
}
