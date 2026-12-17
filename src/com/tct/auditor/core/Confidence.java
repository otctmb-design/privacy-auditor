package com.tct.auditor.core;

/** How sure the app is about a finding. Shown on every finding. */
public enum Confidence {
    CONFIRMED("Confirmed",
        "Your phone reports this setting or state directly."),
    HEURISTIC("Pattern match",
        "This looks like a known pattern, but it could be innocent."),
    SENSOR_ESTIMATE("Sensor estimate",
        "A radio or sensor reading. Walls, metal, other devices and phone differences can throw it off.");

    public final String label;
    public final String meaning;

    Confidence(String label, String meaning) {
        this.label = label;
        this.meaning = meaning;
    }

    public static Confidence parse(String s) {
        try { return valueOf(s); } catch (Exception e) { return HEURISTIC; }
    }
}
