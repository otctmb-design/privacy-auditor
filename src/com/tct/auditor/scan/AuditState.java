package com.tct.auditor.scan;

/** Read-only snapshot the screens draw from (one-way data flow). */
public final class AuditState {
    public final boolean running;
    public final String message;
    public final long lastScanId;
    public final String error;

    public AuditState(boolean running, String message, long lastScanId, String error) {
        this.running = running;
        this.message = message;
        this.lastScanId = lastScanId;
        this.error = error;
    }

    public static final AuditState IDLE = new AuditState(false, "", -1, null);
}
