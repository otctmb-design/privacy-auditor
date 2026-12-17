package com.tct.auditor.scan;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Home Network Map, part 2 (capability 14 plus the weak-spot list): knocks once on a short list of
 * well-known doors on each device found. It never logs in, never sends a password and never tries
 * anything twice. Only runs when you open Home Network Map and tap Run, never in the full audit.
 */
public final class OpenDoorCheck implements CheckSource, Authorizable, Fixable {
    private static final Utility U = Utility.LAN;

    /** Port, plain name, how worrying an open door is (0 info, 1 check, 2 warn), and the fix. */
    static final Object[][] DOORS = {
        {21, "file sharing (FTP, sends passwords unscrambled)", 1, "Turn off FTP in the device's settings, or use its app instead."},
        {22, "remote command line (SSH)", 0, "Fine if you set it up. If not, turn it off in the device's settings."},
        {23, "old remote login (Telnet, no scrambling at all)", 2, "Turn Telnet off in the device's settings. If you can't, update its software or replace it."},
        {80, "web page (setup page)", 0, "Normal for routers, printers and cameras. Make sure its password isn't the factory one."},
        {139, "Windows file sharing (old style)", 1, "Only leave this on if you share folders on purpose."},
        {443, "secure web page", 0, "Normal. Make sure its password isn't the factory one."},
        {445, "Windows file sharing", 1, "Only leave this on if you share folders on purpose, and use a password."},
        {554, "camera video stream (RTSP)", 1, "Make sure the camera has its own password and current software."},
        {1883, "smart-home messages (MQTT)", 1, "Make sure your smart-home hub needs a password for this."},
        {3389, "Windows remote desktop", 1, "Turn off Remote Desktop on that computer if you don't use it."},
        {5555, "Android debugging over Wi-Fi (ADB)", 2, "Turn off wireless debugging in that device's Developer options. Many cheap TV boxes ship with it on."},
        {5900, "remote screen sharing (VNC)", 1, "Turn off screen sharing if you don't use it, or give it a strong password."},
        {8080, "second web page", 0, "Usually a setup page. Make sure its password isn't the factory one."},
        {8443, "second secure web page", 0, "Usually a setup page. Make sure its password isn't the factory one."},
        {9100, "printer port", 0, "Normal for printers."},
    };
    static final int MAX_DEVICES = 40;

    @Override public String name() { return "Open doors on your devices"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return false; }
    @Override public Gate gate(Context c) { return LanMapCheck.lanGate(c); }

    @Override public String reminder(Context c) { return new LanMapCheck().reminder(c); }
    @Override public void authorize(Context c, boolean yes) { new LanMapCheck().authorize(c, yes); }
    @Override public String fixLabel() { return "Open Wi-Fi settings"; }
    @Override public Intent fixIntent(Context c) { return new Intent(Settings.ACTION_WIFI_SETTINGS); }

    @Override
    public List<AuditFinding> run(Context c, final Progress p) throws Exception {
        final Lan.Net n = Lan.current(c);
        LanDiscovery.Result r = LanDiscovery.recent(n);
        if (r == null) r = LanDiscovery.run(c, n, p);
        final List<LanDiscovery.Device> devs = new ArrayList<LanDiscovery.Device>();
        for (LanDiscovery.Device d : r.devices.values()) {
            if (devs.size() >= MAX_DEVICES) break;
            if (!d.ip.equals(n.myIp)) devs.add(d);
        }
        p.say("Knocking once on " + DOORS.length + " common doors on " + devs.size() + " devices...");
        ExecutorService pool = Executors.newFixedThreadPool(16);
        for (final LanDiscovery.Device d : devs) {
            for (final Object[] door : DOORS) {
                pool.execute(new Runnable() {
                    @Override public void run() {
                        int port = (Integer) door[0];
                        boolean greet = port == 21 || port == 22 || port == 23;
                        String ans = LanDiscovery.knock(n, d.ip, port, greet);
                        if (ans != null) {
                            synchronized (d.openPorts) { d.openPorts.put(port, ans); }
                        }
                    }
                });
            }
        }
        pool.shutdown();
        pool.awaitTermination(60, TimeUnit.SECONDS);
        return findings(devs);
    }

    static Object[] door(int port) {
        for (Object[] d : DOORS) if ((Integer) d[0] == port) return d;
        return null;
    }

    static List<AuditFinding> findings(List<LanDiscovery.Device> devs) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        int score = 0;
        List<String> fixes = new ArrayList<String>();
        List<String> later = new ArrayList<String>();
        for (LanDiscovery.Device d : devs) {
            if (d.openPorts.isEmpty()) continue;
            int worst = 0;
            List<String> names = new ArrayList<String>();
            List<String> fixLines = new ArrayList<String>();
            AuditFinding.Builder b = new AuditFinding.Builder("lan:doors:" + d.key(), 14, U).confidence(Confidence.CONFIRMED)
                .title("Open doors on " + d.name()).ev("Address", d.ip);
            for (java.util.Map.Entry<Integer, String> e : d.openPorts.entrySet()) {
                Object[] dr = door(e.getKey());
                if (dr == null) continue;
                int level = (Integer) dr[2];
                worst = Math.max(worst, level);
                score += level == 2 ? 25 : level == 1 ? 8 : 1;
                names.add((String) dr[1]);
                b.ev("Door " + e.getKey(), dr[1] + ("open".equals(e.getValue()) ? "" : " | it said: " + e.getValue()));
                if (level == 2) fixLines.add(0, d.name() + ": " + dr[3]);
                else if (level == 1) fixLines.add(d.name() + ": " + dr[3]);
            }
            for (String f : fixLines) {
                if (worst == 2 && f == fixLines.get(0)) fixes.add(f); else later.add(f);
            }
            Severity sev = worst == 2 ? Severity.WARN : worst == 1 ? Severity.CHECK : Severity.INFO;
            String list = DevicePostureCheck.join(names);
            b.severity(sev).saw(d.name() + " answered on: " + list + ".");
            if (worst == 2) {
                b.normal("Not normal for a home device. This door lets anyone on your Wi-Fi control it, often with no password.")
                    .next(fixLines.isEmpty() ? "Turn the feature off in the device's settings." : fixLines.get(0).substring(d.name().length() + 2));
            } else if (worst == 1) {
                b.normal("Often on by design, but worth a look if you didn't turn it on.")
                    .next(fixLines.isEmpty() ? "Check the device's settings." : fixLines.get(0).substring(d.name().length() + 2));
            } else {
                b.normal("Normal for this kind of device.").next("Make sure it doesn't still use its factory password.");
            }
            out.add(b.build());
        }
        fixes.addAll(later);
        if (score > 100) score = 100;
        AuditFinding.Builder s = new AuditFinding.Builder("lan:score", 14, U).confidence(Confidence.HEURISTIC)
            .title("Home network risk score").ev("Score (0 is best, 100 is worst)", score).ev("Devices checked", devs.size())
            .ev("Doors checked on each", DOORS.length);
        if (score >= 25) {
            s.severity(Severity.WARN).saw("Your network scored " + score + " out of 100 (lower is better).")
                .normal("At least one device has a door that shouldn't be open on a home network.")
                .next("Work through the fix list below, starting at the top, then run this again.");
        } else if (score >= 8) {
            s.severity(Severity.CHECK).saw("Your network scored " + score + " out of 100 (lower is better).")
                .normal("A few things are worth a look, but nothing looks dangerous.").next("See the fix list below.");
        } else {
            s.severity(Severity.GOOD).saw("Your network scored " + score + " out of 100 (lower is better).")
                .normal("Good. Nothing risky answered.").next("Nothing to do. Run this again after you add a new gadget.");
        }
        out.add(s.build());

        AuditFinding.Builder w = new AuditFinding.Builder("lan:weakspots", 14, U).confidence(Confidence.HEURISTIC)
            .title("Fix list for your network");
        if (fixes.isEmpty()) {
            w.severity(Severity.GOOD).saw("Nothing on your network needs fixing from this check.")
                .normal("Good.").next("Keep your router's software up to date and change its factory password if you haven't.");
        } else {
            StringBuilder sb = new StringBuilder();
            int i = 1;
            for (String f : fixes) sb.append(i++).append(". ").append(f).append('\n');
            w.severity(Severity.CHECK).saw(fixes.size() + (fixes.size() == 1 ? " thing" : " things") + " worth fixing, worst first.")
                .normal("These are common on home networks and easy to fix.")
                .next("Start with number 1. The full list is under Evidence.").ev("Fix list", sb.toString().trim());
        }
        out.add(w.build());
        return out;
    }
}
