package com.tct.auditor.data;

import com.tct.auditor.core.AuditFinding;

import java.util.Collections;
import java.util.List;

/** A saved scan. scope is "FULL" or a Utility name. */
public final class ScanRecord {
    public final long id;
    public final long time;
    public final String label;
    public final String scope;
    public final boolean simulated;
    public final boolean baseline;
    public final List<AuditFinding> findings;

    public ScanRecord(long id, long time, String label, String scope, boolean simulated, boolean baseline,
                      List<AuditFinding> findings) {
        this.id = id;
        this.time = time;
        this.label = label;
        this.scope = scope;
        this.simulated = simulated;
        this.baseline = baseline;
        this.findings = findings == null ? Collections.<AuditFinding>emptyList() : Collections.unmodifiableList(findings);
    }
}
