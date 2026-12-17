package com.tct.auditor.core;

/** The 7 compounded tools on the home screen. phase = build phase that makes the real checks work. */
public enum Utility {
    RADAR(1, "Tracker Radar", "Is a Bluetooth tracker or gadget following me?", 3),
    WIFI(2, "Is This Wi-Fi Safe?", "Is the Wi-Fi I'm on set up safely?", 2),
    LAN(3, "Home Network Map", "What's on my own network, and is anything wide open?", 4),
    TAGS(4, "Tag and Card Reader", "What's on this NFC tag? What kind of card is this?", 5),
    PHONE(5, "Phone and App Check", "Is my phone locked down? Which apps have risky powers?", 2),
    SWEEP(6, "Room Sweep Helper", "Help me look for hidden cameras and odd signals.", 5),
    HISTORY(7, "History, Reports and Demo", "What changed? Save a report. Try it with pretend data.", 1);

    public final int number;
    public final String title;
    public final String question;
    public final int phase;

    Utility(int number, String title, String question, int phase) {
        this.number = number;
        this.title = title;
        this.question = question;
        this.phase = phase;
    }

    /** True when this build includes the real (not pretend) checks for this tool. */
    public boolean isBuilt() {
        return phase <= AppInfo.PHASE;
    }

    public static Utility parse(String s) {
        try { return valueOf(s); } catch (Exception e) { return HISTORY; }
    }
}
