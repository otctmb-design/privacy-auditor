package com.tct.auditor.core;

/** Whether a check can run right now, and if not, why in plain words. */
public final class Gate {
    public enum Kind { READY, NEEDS_PERMISSION, NEEDS_AUTHORIZATION, UNSUPPORTED, NOT_YET_BUILT, TURNED_OFF }

    public final Kind kind;
    public final String why;
    public final String[] permissions;

    private Gate(Kind kind, String why, String[] permissions) {
        this.kind = kind;
        this.why = why;
        this.permissions = permissions == null ? new String[0] : permissions;
    }

    public static final Gate READY = new Gate(Kind.READY, "", null);

    public static Gate needsPermission(String why, String... perms) {
        return new Gate(Kind.NEEDS_PERMISSION, why, perms);
    }
    public static Gate needsAuthorization(String why) { return new Gate(Kind.NEEDS_AUTHORIZATION, why, null); }
    public static Gate unsupported(String why) { return new Gate(Kind.UNSUPPORTED, why, null); }
    public static Gate turnedOff(String why) { return new Gate(Kind.TURNED_OFF, why, null); }
    public static Gate notYetBuilt(int phase) {
        return new Gate(Kind.NOT_YET_BUILT, "The real version of this check arrives in build phase " + phase
            + ". Demo mode shows what it will look like.", null);
    }

    public boolean ready() { return kind == Kind.READY; }
}
