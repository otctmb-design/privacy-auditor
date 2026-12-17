package com.tct.auditor.scan;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.rtt.RangingRequest;
import android.net.wifi.rtt.RangingResult;
import android.net.wifi.rtt.RangingResultCallback;
import android.net.wifi.rtt.WifiRttManager;
import android.os.Build;
import android.provider.Settings;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;
import com.tct.auditor.data.Db;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Checks 9 and 10: nearby Wi-Fi networks, look-alike and downgraded hotspots, and distance to your router.
 * Only listens; never connects to or sends anything to other networks. Network addresses are kept only
 * for networks that look suspicious, so the history can't be used as a map of where you've been.
 */
public final class NearbyWifiCheck implements CheckSource, Fixable {
    private static final Utility U = Utility.WIFI;
    static final String NEEDS_LOCATION = "wifi_needs_location";

    @Override public String name() { return "Nearby Wi-Fi"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return true; }

    static boolean needLocation(Context c) {
        return Build.VERSION.SDK_INT < 33 || "1".equals(Db.get(c).setting(NEEDS_LOCATION, "0"));
    }

    @Override
    public Gate gate(Context c) {
        if (!c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI)) return Gate.unsupported("This phone has no Wi-Fi.");
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null || !wm.isWifiEnabled()) return Gate.turnedOff("Wi-Fi is off, so nearby networks can't be listed.");
        boolean loc = needLocation(c);
        List<String> missing = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 33 && !granted(c, Manifest.permission.NEARBY_WIFI_DEVICES)) {
            missing.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        }
        if (loc && !granted(c, Manifest.permission.ACCESS_FINE_LOCATION)) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (!missing.isEmpty()) {
            String why = loc
                ? "Android only shows nearby Wi-Fi names to apps you allow to use Location. This app never reads, "
                    + "keeps or sends where you are."
                : "To list nearby Wi-Fi, Android needs your OK for \"Nearby devices\". This app doesn't use it to find where you are.";
            return Gate.needsPermission(why, missing.toArray(new String[0]));
        }
        if (loc && !locationOn(c)) {
            return Gate.turnedOff("Android hides nearby Wi-Fi while Location is switched off. Turn it on just while you check, "
                + "then off again if you like.");
        }
        return Gate.READY;
    }

    @Override public String fixLabel() { return "Open settings"; }

    @Override
    public Intent fixIntent(Context c) {
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null || !wm.isWifiEnabled()) return new Intent(Settings.ACTION_WIFI_SETTINGS);
        return new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
    }

    static boolean granted(Context c, String p) {
        return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    private static int legacyLocationMode(Context c) {
        try {
            return Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.LOCATION_MODE);
        } catch (Exception e) {
            return 1;
        }
    }

    static boolean locationOn(Context c) {
        if (Build.VERSION.SDK_INT >= 28) {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            return lm != null && lm.isLocationEnabled();
        }
        return legacyLocationMode(c) != 0;
    }

    /** Simplified lock type from a scan result's capability text. */
    static String lock(String caps) {
        String s = caps == null ? "" : caps;
        if (s.contains("WEP")) return "WEP";
        if (s.contains("OWE")) return "OWE";
        if (s.contains("EAP")) return s.contains("SUITE_B") || s.contains("EAP_SUITE_B") ? "WPA3-Enterprise" : "Enterprise";
        if (s.contains("SAE") && s.contains("PSK")) return "WPA2/WPA3";
        if (s.contains("SAE")) return "WPA3";
        if (s.contains("RSN") && s.contains("PSK")) return "WPA2";
        if (s.contains("WPA2-PSK")) return "WPA2";
        if (s.contains("WPA-PSK")) return "WPA (old)";
        return "Open";
    }

    @Override
    @SuppressWarnings("deprecation")
    public List<AuditFinding> run(final Context c, Progress p) throws Exception {
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        p.say("listening for nearby networks");
        final CountDownLatch done = new CountDownLatch(1);
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent i) {
                done.countDown();
            }
        };
        IntentFilter f = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        else c.registerReceiver(r, f);
        boolean fresh;
        try {
            fresh = wm.startScan();
            if (fresh) fresh = done.await(12, TimeUnit.SECONDS);
        } catch (SecurityException e) {
            fresh = false;
        } finally {
            try { c.unregisterReceiver(r); } catch (Exception ignored) { }
        }
        List<ScanResult> results;
        try {
            results = wm.getScanResults();
        } catch (SecurityException e) {
            Db.get(c).setSetting(NEEDS_LOCATION, "1");
            List<AuditFinding> out = new ArrayList<AuditFinding>();
            out.add(AuditCoordinator.skipped(name(), U, "This phone also wants Location allowed before it shows nearby Wi-Fi. "
                + "Open Is This Wi-Fi Safe? and tap Allow."));
            return out;
        }
        if (results == null) results = new ArrayList<ScanResult>();
        if (results.isEmpty() && Build.VERSION.SDK_INT >= 33 && !granted(c, Manifest.permission.ACCESS_FINE_LOCATION)) {
            Db.get(c).setSetting(NEEDS_LOCATION, "1");
        }

        // Our own network (only known when Location is allowed).
        WifiInfo wi = wm.getConnectionInfo();
        String mySsid = wi == null ? null : wi.getSSID();
        if (mySsid == null || mySsid.contains("unknown ssid")) mySsid = null;
        else mySsid = mySsid.replace("\"", "");
        String myBssid = wi == null ? null : wi.getBSSID();
        if ("02:00:00:00:00:00".equals(myBssid)) myBssid = null;
        int myType = Build.VERSION.SDK_INT >= 31 && wi != null ? wi.getCurrentSecurityType() : -1;

        Map<String, Set<String>> locksBySsid = new HashMap<String, Set<String>>();
        Map<String, List<ScanResult>> bySsid = new HashMap<String, List<ScanResult>>();
        int open = 0, wep = 0, hidden = 0, wpa3 = 0;
        Set<String> ssids = new LinkedHashSet<String>();
        for (ScanResult s : results) {
            String ssid = s.SSID == null ? "" : s.SSID;
            String l = lock(s.capabilities);
            if (ssid.isEmpty()) { hidden++; continue; }
            ssids.add(ssid);
            if (l.equals("Open")) open++;
            if (l.equals("WEP")) wep++;
            if (l.startsWith("WPA3") || l.equals("WPA2/WPA3")) wpa3++;
            Set<String> ls = locksBySsid.get(ssid);
            if (ls == null) locksBySsid.put(ssid, ls = new LinkedHashSet<String>());
            ls.add(l);
            List<ScanResult> lst = bySsid.get(ssid);
            if (lst == null) bySsid.put(ssid, lst = new ArrayList<ScanResult>());
            lst.add(s);
        }

        List<AuditFinding> out = new ArrayList<AuditFinding>();
        out.add(new AuditFinding.Builder("wifi:nearby", 9, U).severity(Severity.INFO)
            .title("Wi-Fi networks nearby")
            .saw(ssids.size() + " named networks nearby" + (hidden > 0 ? ", plus " + hidden + " hidden" : "")
                + ". " + open + " have no password" + (wep > 0 ? ", " + wep + " use the broken WEP lock" : "") + ".")
            .normal("Normal. The count changes as you move around.")
            .next("Avoid open networks for anything private.")
            .ev("Fresh scan", fresh ? "yes" : "no (Android limits apps to 4 scans every 2 minutes, so these may be a few minutes old)")
            .ev("Access points heard", results.size()).ev("Offering WPA3", wpa3).build());

        // Same name, different locks: classic fake hotspot sign.
        int flagged = 0;
        for (Map.Entry<String, Set<String>> e : locksBySsid.entrySet()) {
            Set<String> ls = e.getValue();
            if (ls.size() < 2) continue;
            boolean weakMix = ls.contains("Open") || ls.contains("WEP") || ls.contains("WPA (old)");
            if (!weakMix && !e.getKey().equals(mySsid)) continue;
            if (flagged++ >= 5) break;
            boolean mine = e.getKey().equals(mySsid);
            AuditFinding.Builder b = new AuditFinding.Builder("wifi:twin:" + e.getKey(), 9, U)
                .severity(weakMix ? Severity.WARN : Severity.CHECK).confidence(Confidence.HEURISTIC)
                .title("Look-alike Wi-Fi: \"" + e.getKey() + "\"")
                .saw("Two or more networks are called \"" + e.getKey() + "\" but use different locks ("
                    + joinSet(ls) + ")." + (mine ? " One of them is the network you're on." : ""))
                .normal("Sometimes a router simply offers two kinds of lock. A fake copy with a weaker lock is a known trick.")
                .next(mine ? "Make sure your phone joined the one with the password. If unsure, forget the network and rejoin."
                    : "If you use this network, only join the copy with a password.");
            int i = 0;
            for (ScanResult s : bySsid.get(e.getKey())) {
                if (i++ >= 6) break;
                b.ev("Copy " + i, s.BSSID + " · " + lock(s.capabilities) + " · " + s.level + " dBm · " + s.frequency + " MHz");
            }
            out.add(b.build());
        }

        if (mySsid != null) {
            // Similar names to yours.
            List<String> similar = new ArrayList<String>();
            for (String s : ssids) {
                if (!s.equals(mySsid) && mySsid.length() >= 4 && looksLike(s, mySsid)) similar.add(s);
            }
            if (!similar.isEmpty()) {
                out.add(new AuditFinding.Builder("wifi:similar", 9, U).severity(Severity.CHECK).confidence(Confidence.HEURISTIC)
                    .title("Names that look like your Wi-Fi")
                    .saw("Nearby networks with names close to \"" + mySsid + "\": " + DevicePostureCheck.join(similar) + ".")
                    .normal("Could be a neighbour's similar name, or a copy made to trick you.")
                    .next("Double-check the name before joining, and never type your Wi-Fi password into a web page.")
                    .ev("Your network", mySsid).build());
            }
            // Downgrade: your network offers WPA3 but you're on WPA2.
            Set<String> mine = locksBySsid.get(mySsid);
            if (mine != null && myType == WifiInfo.SECURITY_TYPE_PSK && (mine.contains("WPA3") || mine.contains("WPA2/WPA3"))) {
                out.add(new AuditFinding.Builder("wifi:downgrade", 9, U).severity(Severity.CHECK)
                    .title("Using the older Wi-Fi lock")
                    .saw("\"" + mySsid + "\" offers WPA3, but this phone joined with the older WPA2 lock.")
                    .normal("Often harmless (the phone saved the network before WPA3 was turned on). Can also be a downgrade trick.")
                    .next("Forget the network and rejoin so the phone picks WPA3.").build());
            }
            // Same name, different maker (heuristic).
            if (myBssid != null && bySsid.get(mySsid) != null) {
                String myOui = oui(myBssid);
                List<String> odd = new ArrayList<String>();
                for (ScanResult s : bySsid.get(mySsid)) {
                    if (s.BSSID == null || s.BSSID.equalsIgnoreCase(myBssid) || randomized(s.BSSID)) continue;
                    if (myOui != null && !myOui.equals(oui(s.BSSID))) odd.add(s.BSSID + " · " + s.level + " dBm");
                }
                if (!odd.isEmpty() && !randomized(myBssid)) {
                    AuditFinding.Builder b = new AuditFinding.Builder("wifi:othermaker", 9, U).severity(Severity.CHECK)
                        .confidence(Confidence.HEURISTIC).title("Your Wi-Fi name on a different kind of router")
                        .saw("Another router nearby uses your network's name but looks like it's made by a different company.")
                        .normal("Normal if you have a mesh or extender from another brand. Otherwise it could be a copy.")
                        .next("If you have only one router, ask whoever runs this network about it.")
                        .ev("Your router", myBssid);
                    for (int i = 0; i < odd.size() && i < 5; i++) b.ev("Other " + (i + 1), odd.get(i));
                    out.add(b.build());
                }
            }
        }

        p.say("checking distance-to-router support");
        out.add(rtt(c, results, myBssid));
        return out;
    }

    private AuditFinding rtt(Context c, List<ScanResult> results, String myBssid) throws InterruptedException {
        AuditFinding.Builder b = new AuditFinding.Builder("wifi:rtt", 10, U).title("Distance to your router");
        if (Build.VERSION.SDK_INT < 28 || !c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)) {
            return b.severity(Severity.INFO).saw("This phone can't measure its distance to Wi-Fi routers.")
                .normal("Common. Only some phones and routers support it.").next("Nothing to do.").build();
        }
        int responders = 0;
        ScanResult mine = null;
        for (ScanResult s : results) {
            if (s.is80211mcResponder()) {
                responders++;
                if (myBssid != null && myBssid.equalsIgnoreCase(s.BSSID)) mine = s;
            }
        }
        b.ev("Routers nearby that support it", responders);
        if (mine == null || !granted(c, Manifest.permission.ACCESS_FINE_LOCATION)) {
            return b.severity(Severity.INFO).saw("Your phone supports it, but " + (myBssid == null
                    ? "Android hides which router you're on until you allow Location." : "your router doesn't.")
                    + " " + responders + " nearby routers support it.")
                .normal("Common. Few home routers support distance measuring yet.").next("Nothing to do.").build();
        }
        WifiRttManager rm = (WifiRttManager) c.getSystemService(Context.WIFI_RTT_RANGING_SERVICE);
        if (rm == null || !rm.isAvailable()) {
            return b.severity(Severity.INFO).saw("Distance measuring is supported but switched off right now.")
                .normal("It needs Wi-Fi and Location on.").next("Nothing to do.").build();
        }
        final CountDownLatch done = new CountDownLatch(1);
        final List<RangingResult> got = new ArrayList<RangingResult>();
        RangingRequest req = new RangingRequest.Builder().addAccessPoint(mine).build();
        try {
            rm.startRanging(req, new Executor() {
                @Override
                public void execute(Runnable command) {
                    command.run();
                }
            }, new RangingResultCallback() {
                @Override
                public void onRangingFailure(int code) {
                    done.countDown();
                }

                @Override
                public void onRangingResults(List<RangingResult> results) {
                    got.addAll(results);
                    done.countDown();
                }
            });
        } catch (SecurityException e) {
            return b.severity(Severity.INFO).saw("Android didn't allow distance measuring right now.")
                .normal("It needs Location allowed for this app.").next("Nothing to do.").build();
        }
        done.await(6, TimeUnit.SECONDS);
        for (RangingResult rr : got) {
            if (rr.getStatus() == RangingResult.STATUS_SUCCESS) {
                double m = rr.getDistanceMm() / 1000.0;
                return b.severity(Severity.INFO).confidence(Confidence.SENSOR_ESTIMATE)
                    .saw(String.format(Locale.US, "Your router is about %.1f metres (%.0f feet) away.", m, m * 3.28))
                    .normal("A router suddenly much farther away than it should be can mean you joined a different one.")
                    .next("Nothing to do if that sounds right.")
                    .ev("Margin (m)", String.format(Locale.US, "%.1f", rr.getDistanceStdDevMm() / 1000.0)).build();
            }
        }
        return b.severity(Severity.INFO).saw("Your router supports distance measuring but didn't answer this time.")
            .normal("Happens often. Try again closer to it.").next("Nothing to do.").build();
    }

    private static String joinSet(Set<String> s) {
        StringBuilder sb = new StringBuilder();
        for (String x : s) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(x);
        }
        return sb.toString();
    }

    static String oui(String mac) {
        return mac == null || mac.length() < 8 ? null : mac.substring(0, 8).toLowerCase(Locale.US);
    }

    /** Locally administered (randomised or virtual) addresses don't tell us the maker. */
    static boolean randomized(String mac) {
        try {
            int first = Integer.parseInt(mac.substring(0, 2), 16);
            return (first & 0x02) != 0;
        } catch (Exception e) {
            return true;
        }
    }

    /** Close names: differ only by case/spaces/look-alike characters, or by 1-2 letters. */
    static boolean looksLike(String a, String b) {
        String na = norm(a), nb = norm(b);
        if (na.equals(nb)) return true;
        return edit(a.toLowerCase(Locale.US), b.toLowerCase(Locale.US)) <= (b.length() >= 8 ? 2 : 1);
    }

    private static String norm(String s) {
        return s.toLowerCase(Locale.US).replace(" ", "").replace("_", "").replace("-", "")
            .replace('0', 'o').replace('1', 'l').replace('i', 'l').replace('5', 's');
    }

    static int edit(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }
}
