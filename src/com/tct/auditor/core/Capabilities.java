package com.tct.auditor.core;

import java.util.ArrayList;
import java.util.List;

/** The 37 capabilities from the plan, each mapped to its tool. Index = capability number. */
public final class Capabilities {
    private Capabilities() {}

    public static final String[] NAMES = {
        "",
        "Tracker signal reader (AirTag, SmartTag, Tile, Chipolo, Eufy, Pebblebee, DULT)",
        "Seen-again engine (same gadget across places, no GPS)",
        "Follow-me mode (signal trend and encounter timeline)",
        "Raw signal and hex viewer",
        "Gadget service inspector (on your tap only; reads, never writes)",
        "Paired devices and Bluetooth patch level",
        "Pairing and address-privacy helper",
        "Beacon type sorter (iBeacon, Eddystone, Find My style, other)",
        "Fake hotspot and downgrade warnings",
        "Wi-Fi distance to router (RTT)",
        "Device finder on your network, with maker names",
        "Smart-device announcements (SSDP and UPnP)",
        "Network services list (mDNS)",
        "Open-door check, risk score and offline weak-spot list",
        "Router, DNS, VPN snapshot and data spikes per app",
        "Website certificate checker",
        "Sign-in page and redirect check",
        "Wi-Fi band, channel and lock-type check",
        "NFC tag reader (type, ID, memory, lock, link or text)",
        "Card type reader (payment apps on the card, nothing more)",
        "Phone security basics (Android version, patch, key storage)",
        "Root and unlock signs",
        "App installer and permission review",
        "VPN, proxy and clipboard helper",
        "Developer options, USB debugging and screen lock",
        "App open-door review (exported parts, debug builds)",
        "Camera, mic and location app summary",
        "Magnet meter",
        "Camera lens and infrared light helper",
        "Phone signal and sound spectrum monitor",
        "Legal and \"your network only\" reminders",
        "Permission and scan-limit handling",
        "On-phone storage (SQLite)",
        "What changed since last scan",
        "Report export (JSON, CSV, HTML, PDF)",
        "Demo mode with pretend data",
        "Confidence label and next step on every finding",
    };

    /** Tool for each capability (index 1..37). */
    private static final Utility[] OWNER = {
        null,
        Utility.RADAR, Utility.RADAR, Utility.RADAR, Utility.RADAR, Utility.RADAR,
        Utility.PHONE, Utility.RADAR, Utility.RADAR,
        Utility.WIFI, Utility.WIFI, Utility.LAN, Utility.LAN, Utility.LAN, Utility.LAN,
        Utility.WIFI, Utility.WIFI, Utility.WIFI, Utility.WIFI,
        Utility.TAGS, Utility.TAGS,
        Utility.PHONE, Utility.PHONE, Utility.PHONE, Utility.WIFI, Utility.PHONE, Utility.PHONE, Utility.PHONE,
        Utility.SWEEP, Utility.SWEEP, Utility.SWEEP,
        Utility.HISTORY, Utility.HISTORY, Utility.HISTORY, Utility.HISTORY, Utility.HISTORY, Utility.HISTORY,
        Utility.HISTORY,
    };

    public static final int COUNT = 37;

    public static Utility owner(int capability) {
        return capability >= 1 && capability <= COUNT ? OWNER[capability] : Utility.HISTORY;
    }

    public static String name(int capability) {
        return capability >= 1 && capability <= COUNT ? NAMES[capability] : "";
    }

    public static List<Integer> forUtility(Utility u) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 1; i <= COUNT; i++) if (OWNER[i] == u) out.add(i);
        return out;
    }
}
