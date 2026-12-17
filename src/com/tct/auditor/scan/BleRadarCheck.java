package com.tct.auditor.scan;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tracker Radar's one-time listen (capabilities 1, 2, 4, 7, 8). Listens for 10 seconds, sorts what it hears,
 * points out trackers, and checks whether any tracker has been heard in earlier, separate listens.
 * Never connects, never uses GPS, never saves radio addresses (only a scrambled short code).
 */
public final class BleRadarCheck implements CheckSource, Fixable {
    private static final Utility U = Utility.RADAR;
    public static final long LISTEN_MS = 10000;

    @Override public String name() { return "Bluetooth tracker listen"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return true; }

    @Override
    public Gate gate(Context c) {
        return radioGate(c);
    }

    /** Shared by the one-time listen and follow-me mode. */
    public static Gate radioGate(Context c) {
        if (!Ble.hasBle(c)) return Gate.unsupported("This phone can't listen for Bluetooth Low Energy gadgets.");
        if (!Ble.canScan(c)) {
            String why = Build.VERSION.SDK_INT >= 31
                ? "To hear nearby trackers, Android needs your OK for \"Nearby devices\". This app has told Android it "
                    + "will never use it to work out where you are."
                : "On this Android version, apps can only hear Bluetooth gadgets if you allow Location. This app never "
                    + "reads, keeps or sends where you are.";
            return Gate.needsPermission(why, Ble.scanPermissions());
        }
        BluetoothAdapter a = Ble.adapter(c);
        if (a == null || !a.isEnabled()) return Gate.turnedOff("Bluetooth is off, so there's nothing to listen with.");
        if (Build.VERSION.SDK_INT < 31 && !NearbyWifiCheck.locationOn(c)) {
            return Gate.turnedOff("On this Android version, Bluetooth listening only works while Location is switched on.");
        }
        return Gate.READY;
    }

    @Override public String fixLabel() { return "Open settings"; }

    @Override
    public Intent fixIntent(Context c) {
        BluetoothAdapter a = Ble.adapter(c);
        if (a == null || !a.isEnabled()) return new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
        return new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
    }

    @Override
    public List<AuditFinding> run(Context c, Progress p) throws Exception {
        p.say("listening for Bluetooth gadgets for 10 seconds");
        long session = System.currentTimeMillis();
        List<Ble.Seen> seen;
        try {
            seen = Ble.listen(c, LISTEN_MS, false);
        } catch (Ble.ScanRefused e) {
            List<AuditFinding> out = new ArrayList<AuditFinding>();
            out.add(new AuditFinding.Builder("radar:refused", 32, U).severity(Severity.INFO).title("Bluetooth listen paused")
                .saw(e.getMessage()).normal("Android limits how often apps can listen, to save battery.")
                .next("Wait 30 seconds, then run Tracker Radar again.").ev("Android code", e.code).build());
            return out;
        }
        SeenAgain.record(c, seen, session);
        return findings(c, seen, session);
    }

    static List<AuditFinding> findings(Context c, List<Ble.Seen> seen, long now) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        out.add(sorter(seen));

        Map<Ble.Kind, List<Ble.Seen>> trackers = new LinkedHashMap<Ble.Kind, List<Ble.Seen>>();
        for (Ble.Seen s : seen) {
            if (!s.kind.tracker) continue;
            List<Ble.Seen> l = trackers.get(s.kind);
            if (l == null) trackers.put(s.kind, l = new ArrayList<Ble.Seen>());
            l.add(s);
        }
        if (trackers.isEmpty()) {
            out.add(new AuditFinding.Builder("radar:none", 1, U).severity(Severity.GOOD).confidence(Confidence.HEURISTIC)
                .title("No trackers heard")
                .saw("No tracker-style Bluetooth signals were heard in 10 seconds.")
                .normal("Good. A tracker that is switched off, out of battery or out of range can't be heard.")
                .next("If you're still worried, run it again in your car or near your bag, or use follow-me mode on a trip.")
                .build());
        }
        for (Map.Entry<Ble.Kind, List<Ble.Seen>> e : trackers.entrySet()) out.add(trackerFinding(e.getKey(), e.getValue()));

        long day = now - 24L * 3600 * 1000;
        boolean anyAgain = false;
        for (Ble.Seen s : seen) {
            if (!s.kind.tracker) continue;
            SeenAgain.Story st = SeenAgain.story(c, s.fingerprint(), day);
            if (!st.seenAgain()) continue;
            anyAgain = true;
            out.add(againFinding(s, st));
        }
        if (!anyAgain) {
            for (Ble.Kind k : trackers.keySet()) {
                if (!k.away) continue;
                SeenAgain.Story st = SeenAgain.story(c, SeenAgain.kindKey(k), day);
                if (!st.seenAgain()) continue;
                out.add(new AuditFinding.Builder("radar:againkind:" + k.name(), 2, U).severity(Severity.CHECK)
                    .confidence(Confidence.HEURISTIC).title(k.label + " heard at several times today")
                    .saw("A " + k.plain + " that is away from its owner was heard in " + st.moments
                        + " separate listens over " + minutes(st.last - st.first) + ".")
                    .normal("Could be different trackers each time, because they change their radio address. On busy "
                        + "streets and transport it's common to hear several.")
                    .next("Turn on follow-me mode for your next trip. If one keeps showing up, check your bag, coat and car.")
                    .ev("Separate listens", st.moments).ev("Signal trend", st.trend()).build());
            }
        }
        out.add(myPhone(c));
        return out;
    }

    private static AuditFinding sorter(List<Ble.Seen> seen) {
        Map<Ble.Kind, Integer> counts = new LinkedHashMap<Ble.Kind, Integer>();
        for (Ble.Kind k : Ble.Kind.values()) counts.put(k, 0);
        for (Ble.Seen s : seen) counts.put(s.kind, counts.get(s.kind) + 1);
        AuditFinding.Builder b = new AuditFinding.Builder("radar:sorter", 8, U).severity(Severity.INFO)
            .confidence(Confidence.HEURISTIC).title("What's broadcasting nearby")
            .saw(seen.isEmpty() ? "No Bluetooth gadgets were heard in 10 seconds."
                : seen.size() + (seen.size() == 1 ? " Bluetooth gadget" : " Bluetooth gadgets") + " heard in 10 seconds.")
            .normal("Phones, watches, headphones, cars and TVs all broadcast all the time. Most of it is harmless.")
            .next("Nothing to do unless a tracker is listed below.");
        for (Map.Entry<Ble.Kind, Integer> e : counts.entrySet()) {
            if (e.getValue() > 0) b.ev(e.getKey().plain, e.getValue());
        }
        if (Build.VERSION.SDK_INT >= 31) {
            b.ev("Note", "Android hides some shop and location beacons from apps that promise not to work out location, "
                + "as this one does.");
        }
        return b.build();
    }

    private static AuditFinding trackerFinding(Ble.Kind k, List<Ble.Seen> list) {
        Ble.Seen closest = list.get(0);
        for (Ble.Seen s : list) if (s.bestRssi > closest.bestRssi) closest = s;
        int n = list.size();
        AuditFinding.Builder b = new AuditFinding.Builder("radar:tracker:" + k.name(), 1, U)
            .confidence(Confidence.HEURISTIC).title(k.label + (n > 1 ? " (" + n + ")" : ""))
            .ev("Type", k.plain).ev("How many", n)
            .ev("Closest one", Ble.distance(closest.bestRssi) + " (sensor estimate)")
            .ev("Signal", closest.bestRssi + " dBm").ev("Raw signal (hex)", Ble.hex(closest.raw));
        String count = n == 1 ? "One " + k.plain : n + " of type " + k.plain;
        if (k.away) {
            b.severity(Severity.CHECK)
                .saw(count + " " + (n == 1 ? "is" : "are") + " nearby and " + (n == 1 ? "says it is" : "say they are")
                    + " away from " + (n == 1 ? "its" : "their") + " owner. The closest is " + Ble.distance(closest.bestRssi) + ".")
                .normal("Usually innocent: someone's lost keys, a bag on a bus, or a tracker in a shared car. It matters "
                    + "if the same one keeps showing up wherever you go.")
                .next("Run Tracker Radar again later or turn on follow-me mode. If it keeps showing up, check your bag, "
                    + "coat and car. If you feel unsafe, contact the police and keep the tracker as evidence.");
        } else if (k == Ble.Kind.FINDMY_NEAR || k == Ble.Kind.GOOGLE_NEAR) {
            b.severity(Severity.INFO)
                .saw(count + " " + (n == 1 ? "is" : "are") + " nearby and close to " + (n == 1 ? "its" : "their") + " owner.")
                .normal("Normal. Its owner is probably someone near you, or it's yours.")
                .next("Nothing to do.");
        } else {
            b.severity(Severity.INFO)
                .saw(count + " " + (n == 1 ? "is" : "are") + " nearby. The closest is " + Ble.distance(closest.bestRssi) + ".")
                .normal("This kind doesn't say whether its owner is nearby, so the app can't tell. Usually it's someone's keys or bag.")
                .next("If it keeps showing up wherever you go, follow-me mode will flag it.");
        }
        return b.build();
    }

    private static AuditFinding againFinding(Ble.Seen s, SeenAgain.Story st) {
        AuditFinding.Builder b = new AuditFinding.Builder("radar:again:" + s.fingerprint(), 2, U)
            .confidence(Confidence.HEURISTIC).title("The same " + s.kind.label.toLowerCase() + " keeps showing up")
            .ev("Separate listens", st.moments).ev("First heard", time(st.first)).ev("Last heard", time(st.last))
            .ev("Signal over time", st.bars()).ev("Signal trend", st.trend()).ev("Code for this tracker", s.fingerprint());
        if (s.kind.away) {
            return b.severity(Severity.WARN)
                .saw("This tracker, away from its owner, was heard in " + st.moments + " separate listens over "
                    + minutes(st.last - st.first) + ". It's " + Ble.distance(s.bestRssi) + " right now.")
                .normal("Not normal for a stranger's tracker. It could be in something you carry, or in a shared car or home.")
                .next("Check your bag, pockets, coat lining and car. Your phone's own unknown-tracker alert, or the "
                    + "tracker's maker app, can make it play a sound. If you feel unsafe, contact the police before removing it.")
                .build();
        }
        return b.severity(Severity.CHECK)
            .saw("This tracker was heard in " + st.moments + " separate listens over " + minutes(st.last - st.first) + ".")
            .normal("Often it belongs to someone you live or travel with, or it's yours.")
            .next("If you don't know whose it is, look for it in your things and your car.")
            .build();
    }

    private static AuditFinding myPhone(Context c) {
        AuditFinding.Builder b = new AuditFinding.Builder("radar:myphone", 7, U).title("Your phone's own Bluetooth privacy")
            .ev("Radio address", "Android changes your phone's broadcast address regularly, so others can't follow it");
        BluetoothAdapter a = Ble.adapter(c);
        boolean canRead = Build.VERSION.SDK_INT < 31 || Ble.granted(c, Manifest.permission.BLUETOOTH_SCAN);
        if (a != null && canRead) {
            try {
                if (a.getScanMode() == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE) {
                    return b.severity(Severity.CHECK)
                        .saw("Your phone is visible to everyone nearby right now (Bluetooth settings or pairing screen is open).")
                        .normal("Fine while you pair something. It switches off by itself after a short time.")
                        .next("Close the Bluetooth pairing screen when you're done.").build();
                }
            } catch (SecurityException ignored) { }
        }
        if (a != null && (Build.VERSION.SDK_INT < 31 || Ble.granted(c, Manifest.permission.BLUETOOTH_CONNECT))) {
            try {
                String name = a.getName();
                if (name != null) b.ev("Your phone's Bluetooth name", name);
            } catch (SecurityException ignored) { }
        }
        return b.severity(Severity.GOOD)
            .saw("Your phone isn't open for pairing, and it hides its radio address from other gadgets.")
            .normal("Fine. Your phone's Bluetooth name can still be seen by gadgets you pair with.")
            .next("If the name includes your full name, consider changing it in Bluetooth settings.").build();
    }

    static String minutes(long ms) {
        long m = ms / 60000;
        if (m < 60) return m + (m == 1 ? " minute" : " minutes");
        long h = m / 60;
        return h + (h == 1 ? " hour" : " hours") + (m % 60 > 0 ? " " + (m % 60) + " min" : "");
    }

    static String time(long t) {
        return new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(new java.util.Date(t));
    }
}
