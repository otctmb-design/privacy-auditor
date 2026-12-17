package com.tct.auditor.core;

/** How much a finding matters, in plain words. Ordered from most to least urgent. */
public enum Severity {
    WARN("Act on this", 0xFFE53935),
    CHECK("Worth checking", 0xFFFFB300),
    INFO("Good to know", 0xFF42A5F5),
    GOOD("Looks fine", 0xFF43A047);

    public final String label;
    public final int color;

    Severity(String label, int color) {
        this.label = label;
        this.color = color;
    }

    public static Severity parse(String s) {
        try { return valueOf(s); } catch (Exception e) { return INFO; }
    }
}
