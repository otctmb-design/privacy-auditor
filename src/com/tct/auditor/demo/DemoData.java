package com.tct.auditor.demo;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Capabilities;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.List;

/**
 * Demo / Simulated Audit Mode (capability 36). Pretend findings for every tool so the whole app can be tried
 * without permissions. Every finding here is marked simulated. Nothing in this file touches a real radio.
 */
public final class DemoData {
    private DemoData() {}

    private static final Severity W = Severity.WARN, C = Severity.CHECK, I = Severity.INFO, G = Severity.GOOD;
    private static final Confidence OK = Confidence.CONFIRMED, PM = Confidence.HEURISTIC, SE = Confidence.SENSOR_ESTIMATE;

    private static AuditFinding.Builder f(String key, int cap, Severity s, Confidence c, String title, String saw,
                                          String normal, String next) {
        return new AuditFinding.Builder(key, cap, Capabilities.owner(cap)).severity(s).confidence(c).title(title)
            .saw(saw).normal(normal).next(next).simulated(true);
    }

    /** The "trusted scan from last week" used to show what changed. */
    public static List<AuditFinding> baseline() {
        List<AuditFinding> l = common();
        l.add(f("phone.devoptions", 25, C, OK, "Developer options are on",
            "The hidden developer menu is switched on, but USB debugging is off.",
            "Common for people who tinker. It's only risky together with USB debugging.",
            "If you don't use it, turn it off in Settings > System > Developer options.")
            .ev("development_settings_enabled", 1).ev("adb_enabled", 0).build());
        l.add(f("lan.host:smart-plug", 11, G, PM, "Smart plug on your network",
            "A smart plug answered on your home network.",
            "Normal if you own one.",
            "Nothing to do.").ev("vendor", "Example Plug Co. (pretend)").ev("address", "192.168.1.31").build());
        return l;
    }

    /** "Today's" scan: same base plus new issues, one fixed issue and one device gone. */
    public static List<AuditFinding> current() {
        List<AuditFinding> l = common();
        l.add(f("phone.devoptions", 25, G, OK, "Developer options are off",
            "The hidden developer menu and USB debugging are both off.",
            "This is the safest setting for most people.",
            "Nothing to do.").ev("development_settings_enabled", 0).ev("adb_enabled", 0).build());
        l.add(f("radar.follow:findmy-1", 2, W, PM, "An unknown tracker keeps showing up near you",
            "A Find My style tracker that isn't paired to this phone was nearby at 4 different times over 3 hours, "
                + "including after you moved.",
            "Friends' and family members' trackers can do this too, but a tracker you don't know that moves with "
                + "you is worth checking.",
            "Check your bag, pockets, coat and car. If you find one, use Apple's Tracker Detect or your phone's "
                + "unknown tracker alerts, and contact police if you feel unsafe.")
            .ev("encounters", 4).ev("span_minutes", 182).ev("type", "Find My (offline finding)")
            .ev("company_id", "0x004C").ev("payload_type", "0x12").build());
        l.add(f("radar.trend:findmy-1", 3, C, SE, "That tracker's signal is steady and close",
            "Its signal stayed strong (about 1 to 3 metres away) for the last 20 minutes.",
            "Signal strength is only a rough distance guess.",
            "Use Follow-me mode and walk around. If the signal stays strong, it's probably on you.")
            .ev("rssi_avg_dbm", -58).ev("rssi_trend", "steady").ev("tx_power_dbm", "not sent").build());
        l.add(f("wifi.twin:CoffeeHouse", 9, W, PM, "Look-alike Wi-Fi nearby",
            "Two hotspots both called \"CoffeeHouse\" are nearby. One has a password, the other is open.",
            "Big venues often run several hotspots, but a copy with weaker security is a classic fake-hotspot trick.",
            "Ask staff which one is theirs. Use the one with a password, or use mobile data.")
            .ev("ssid", "CoffeeHouse").ev("bssid_a", "aa:bb:cc:00:00:01 WPA2").ev("bssid_b", "aa:bb:cc:99:00:07 OPEN")
            .build());
        l.add(f("phone.app:com.example.flashlightpro", 23, C, PM, "New app from outside the Play Store",
            "\"Flashlight Pro\" was installed from a file and can draw over other apps and read notifications.",
            "A flashlight app doesn't need those powers.",
            "If you don't remember installing it, uninstall it in Settings > Apps.")
            .ev("package", "com.example.flashlightpro").ev("installer", "com.android.packageinstaller (sideload)")
            .ev("risky_powers", "SYSTEM_ALERT_WINDOW, notification listener").build());
        l.add(f("lan.port:cam-1:23", 14, W, OK, "Camera on your network has an open remote-login door",
            "A camera at 192.168.1.40 answers on port 23 (Telnet), an old way to log in without encryption.",
            "Old or cheap cameras often ship like this. It's a common way they get hacked.",
            "Update the camera's firmware, change its default password, or unplug it if you don't use it.")
            .ev("address", "192.168.1.40").ev("port", 23).ev("banner", "BusyBox telnetd (pretend)")
            .ev("reference", "Default-login risk, offline list entry 12").build());
        return l;
    }

    /** Findings shared by both scans, covering the rest of the 37 capabilities. */
    private static List<AuditFinding> common() {
        List<AuditFinding> l = new ArrayList<AuditFinding>();
        // Tracker Radar
        l.add(f("radar.trackers:own", 1, G, PM, "Your own trackers nearby",
            "2 trackers that are paired to you (a Tile and a SmartTag) were seen.",
            "Normal. These are yours.",
            "Nothing to do.").ev("types", "Tile, Samsung SmartTag").build());
        l.add(f("radar.raw:sample", 4, I, OK, "Raw signal sample saved",
            "The app kept the raw bytes of 12 signals so you can inspect them.",
            "For curious users. You don't need to read them.",
            "Open Tracker Radar > Raw viewer if you want to look.")
            .ev("example_hex", "1EFF4C0012190010A1B2C3...").ev("ad_structures", "Flags, Manufacturer data").build());
        l.add(f("radar.gatt:headphones", 5, G, OK, "Headphones' services look normal",
            "You inspected your headphones. They only allow changes after pairing.",
            "Normal for paired audio devices.",
            "Nothing to do.").ev("services", "Battery, Device Information, Audio").ev("open_writes", 0).build());
        l.add(f("phone.bt.bonded", 6, I, OK, "4 Bluetooth devices are paired",
            "Paired: car, headphones, watch, a speaker. Your security patch is from 2 months ago.",
            "Normal. Older patches can miss Bluetooth fixes.",
            "Remove pairings you no longer use. Install updates when offered.")
            .ev("bonded_count", 4).ev("security_patch", "2026-10-05").build());
        l.add(f("radar.privacy", 7, G, OK, "Your phone hides its Bluetooth address",
            "Your phone changes its Bluetooth address over time and isn't visible to strangers.",
            "This is good. It makes your phone harder to follow.",
            "Nothing to do. Keep \"visible to other devices\" off when not pairing.").build());
        l.add(f("radar.beacons", 8, I, PM, "Store beacons nearby",
            "3 shop beacons (iBeacon and Eddystone) were nearby.",
            "Normal in stores and malls. They send signals, they don't track you on their own.",
            "Nothing to do.").ev("ibeacon", 2).ev("eddystone_url", 1).build());
        // Wi-Fi
        l.add(f("wifi.rtt", 10, I, SE, "Router distance not available",
            "Your phone or router doesn't support Wi-Fi distance measuring.",
            "Very common. Few routers support it.",
            "Nothing to do.").build());
        l.add(f("wifi.gateway", 15, G, OK, "Router and DNS look normal",
            "Your router and DNS server are on your local network and didn't change.",
            "Normal.",
            "Nothing to do.").ev("gateway", "192.168.1.1").ev("dns", "192.168.1.1").ev("vpn", "off").build());
        l.add(f("wifi.data:com.example.game", 15, C, OK, "An app used a lot of data overnight",
            "\"Puzzle Game\" used 380 MB on Wi-Fi between 1 and 4 a.m.",
            "Could be a big update, or an app doing more than it should.",
            "Open the app's data usage in Settings and decide if that makes sense.")
            .ev("bytes", 398458880).ev("window", "01:00-04:00").build());
        l.add(f("wifi.tls:router", 16, C, OK, "Router page has an expired certificate",
            "Your router's settings page uses a security certificate that expired in March.",
            "Common on home routers. Your browser will warn you each time.",
            "Update the router's firmware, which often renews it.")
            .ev("host", "192.168.1.1").ev("not_after", "2026-03-14").ev("hostname_match", "no").build());
        l.add(f("wifi.portal", 17, G, OK, "No redirect or sign-in page",
            "A test request reached the internet without being redirected.",
            "Normal on home Wi-Fi.",
            "Nothing to do.").build());
        l.add(f("wifi.hygiene:HomeNet", 18, I, OK, "Your Wi-Fi uses WPA2 on 5 GHz",
            "Lock type WPA2, channel 36 (5 GHz), 3 other networks on this channel.",
            "WPA2 is fine. WPA3 is newer and stronger if your router offers it.",
            "Optional: switch to WPA3 or WPA2/WPA3 mixed in your router settings.")
            .ev("security", "WPA2-PSK").ev("band", "5 GHz").ev("channel", 36).build());
        l.add(f("wifi.vpn", 24, I, OK, "No VPN or proxy in use",
            "Your traffic goes straight through the Wi-Fi.",
            "Fine at home. On public Wi-Fi a trusted VPN adds protection.",
            "On public Wi-Fi, consider a reputable VPN.").build());
        // Home Network Map
        l.add(f("lan.ssdp", 12, I, OK, "2 smart devices announce themselves",
            "A TV and a speaker announce themselves on your network (UPnP).",
            "Normal for media devices.",
            "If your router lets apps open ports by themselves (UPnP), consider turning that off.")
            .ev("devices", "TV, speaker").build());
        l.add(f("lan.mdns", 13, I, OK, "5 network services found",
            "Printer, Chromecast, AirPlay speaker and two web pages were listed.",
            "Normal for a home network.",
            "Nothing to do unless you don't recognise one.").ev("types", "_ipp, _googlecast, _airplay, _http x2").build());
        // Tags
        l.add(f("tags.last", 19, I, OK, "Last tag: a web link",
            "An NFC sticker held a link to example.com and can still be rewritten.",
            "Anyone could change an unlocked public sticker.",
            "Don't open links from stickers you don't trust. Lock your own tags.")
            .ev("type", "NTAG213").ev("locked", "no").ev("ndef", "URI https://example.com").build());
        l.add(f("tags.card", 20, G, OK, "Card supports Visa contactless",
            "The card lists one payment app (Visa). No card number was read.",
            "Normal for a contactless card.",
            "Nothing to do. Use an RFID sleeve if you want extra peace of mind.")
            .ev("aids", "A0000000031010").build());
        // Phone
        l.add(f("phone.basics", 21, G, OK, "Phone is encrypted and up to date",
            "Android 15, hardware key storage, storage encrypted, security patch 2 months old.",
            "Good.",
            "Keep installing updates.").ev("sdk", 35).ev("strongbox", "yes").build());
        l.add(f("phone.root", 22, G, PM, "No signs of root or unlocked bootloader",
            "Release build, no root tools found.",
            "Good.",
            "Nothing to do.").ev("build_tags", "release-keys").build());
        l.add(f("phone.components", 26, I, OK, "3 apps open doors to other apps",
            "3 apps let other apps start parts of them without a permission.",
            "Usually harmless (shortcuts, sharing).",
            "Nothing to do unless one is an app you don't trust.").build());
        l.add(f("phone.sensitive", 27, I, OK, "7 apps can use your camera or microphone",
            "7 apps hold camera or microphone permission, 3 hold location all the time.",
            "Check that each one makes sense.",
            "Open Settings > Security & privacy > Privacy dashboard to see recent use.").build());
        // Sweep
        l.add(f("sweep.mag", 28, I, SE, "Magnet meter: one strong spot",
            "A strong magnetic reading near the TV stand.",
            "TVs, speakers and wiring cause this.",
            "Look around that spot with the lens helper. A reading alone proves nothing.")
            .ev("baseline_uT", 48).ev("peak_uT", 312).build());
        l.add(f("sweep.lens", 29, I, SE, "Lens helper ready",
            "Use the flashlight view to look for small glints that bounce straight back.",
            "Glass, screws and plastic shine too.",
            "Check smoke alarms, clocks, chargers and vents.").build());
        l.add(f("sweep.spectrum", 30, G, SE, "No odd tones or signal jumps",
            "Phone signal was steady and no unusual high-pitched tones were heard.",
            "Good.",
            "Nothing to do.").build());
        // App rules
        l.add(f("app.rules", 31, I, OK, "Network checks need your OK",
            "Device finding ran only on \"HomeNet\", which you confirmed is yours.",
            "This is how the app keeps scanning legal.",
            "Nothing to do.").build());
        l.add(f("app.limits", 32, I, OK, "Wi-Fi scan results are 40 seconds old",
            "Android allows 4 Wi-Fi scans every 2 minutes, so the app reused a recent scan.",
            "Normal.",
            "Run the Wi-Fi check again in a minute for fresher results.").build());
        l.add(f("app.demo", 36, I, OK, "This is pretend data",
            "Demo mode is on. None of these findings are about your real phone.",
            "Demo mode shows how every tool works.",
            "Turn off Demo mode on the home screen to run real checks.").build());
        return l;
    }

    public static List<AuditFinding> forUtility(Utility u) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        for (AuditFinding f : current()) if (f.utility == u) out.add(f);
        return out;
    }

    public static List<AuditFinding> baselineForUtility(Utility u) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        for (AuditFinding f : baseline()) if (f.utility == u) out.add(f);
        return out;
    }
}
