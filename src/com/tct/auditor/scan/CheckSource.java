package com.tct.auditor.scan;

import android.content.Context;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Utility;

import java.util.List;

/** One real check (or group of checks) that turns phone readings into plain-English findings. */
public interface CheckSource {
    String name();

    Utility utility();

    /** True when the one-tap Full Safe Audit may run this without asking anything extra. */
    boolean inFullAudit();

    /** Whether it can run right now (permissions, hardware, authorization). */
    Gate gate(Context c);

    /** Runs on a background thread. */
    List<AuditFinding> run(Context c, Progress p) throws Exception;

    interface Progress {
        void say(String message);
    }
}
