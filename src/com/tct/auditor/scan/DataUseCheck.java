package com.tct.auditor.scan;

import android.app.AppOpsManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Part of check 15: which apps used the most data in the last day, and sudden jumps. Needs Usage access. */
public final class DataUseCheck implements CheckSource, Fixable {
    private static final Utility U = Utility.WIFI;
    private static final long DAY = 24L * 3600 * 1000;
    private static final long SPIKE_MIN = 100L * 1024 * 1024;

    @Override public String name() { return "Data use per app"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return true; }

    @SuppressWarnings("deprecation")
    static boolean hasUsageAccess(Context c) {
        AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
        if (ops == null) return false;
        int mode = Build.VERSION.SDK_INT >= 29
            ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
            : ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    @Override
    public Gate gate(Context c) {
        if (!hasUsageAccess(c)) {
            return Gate.turnedOff("To see how much data each app uses, turn on \"Usage access\" for Privacy Auditor "
                + "in the screen that opens. It only reads totals; nothing leaves the phone.");
        }
        return Gate.READY;
    }

    @Override public String fixLabel() { return "Open Usage access"; }
    @Override public Intent fixIntent(Context c) { return new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS); }

    @Override
    public List<AuditFinding> run(Context c, Progress p) throws Exception {
        NetworkStatsManager nsm = (NetworkStatsManager) c.getSystemService(Context.NETWORK_STATS_SERVICE);
        long now = System.currentTimeMillis();
        p.say("adding up the last day of data use");
        Map<Integer, Long> day = new HashMap<Integer, Long>();
        Map<Integer, Long> week = new HashMap<Integer, Long>();
        add(nsm, ConnectivityManager.TYPE_WIFI, now - DAY, now, day);
        add(nsm, ConnectivityManager.TYPE_MOBILE, now - DAY, now, day);
        p.say("comparing with the week before");
        add(nsm, ConnectivityManager.TYPE_WIFI, now - 8 * DAY, now - DAY, week);
        add(nsm, ConnectivityManager.TYPE_MOBILE, now - 8 * DAY, now - DAY, week);

        PackageManager pm = c.getPackageManager();
        List<Map.Entry<Integer, Long>> top = new ArrayList<Map.Entry<Integer, Long>>(day.entrySet());
        Collections.sort(top, new Comparator<Map.Entry<Integer, Long>>() {
            @Override
            public int compare(Map.Entry<Integer, Long> a, Map.Entry<Integer, Long> b) {
                return Long.compare(b.getValue(), a.getValue());
            }
        });
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        AuditFinding.Builder sum = new AuditFinding.Builder("data:top", 15, U).severity(Severity.INFO)
            .title("Data use in the last day");
        long total = 0;
        for (Map.Entry<Integer, Long> e : top) total += e.getValue();
        for (int i = 0; i < top.size() && i < 5; i++) {
            sum.ev((i + 1) + ". " + uidName(pm, top.get(i).getKey()), Sys.mb(top.get(i).getValue()));
        }
        out.add(sum.saw("The phone used " + Sys.mb(total) + " of data in the last 24 hours"
                + (top.isEmpty() ? "." : ". The biggest user was " + uidName(pm, top.get(0).getKey()) + "."))
            .normal("Video, music, backups and updates use the most. Totals are counted by Android.")
            .next("Open technical details for the top five.").build());

        int spikes = 0;
        for (Map.Entry<Integer, Long> e : top) {
            int uid = e.getKey();
            long d = e.getValue();
            long avg = (week.containsKey(uid) ? week.get(uid) : 0L) / 7;
            if (d < SPIKE_MIN || d < avg * 4 || uid < Process.FIRST_APPLICATION_UID) continue;
            if (spikes++ >= 5) break;
            String name = uidName(pm, uid);
            String[] pk = pm.getPackagesForUid(uid);
            AuditFinding.Builder b = new AuditFinding.Builder("data:spike:" + (pk != null && pk.length > 0 ? pk[0] : uid), 15, U)
                .severity(Severity.CHECK).confidence(Confidence.HEURISTIC)
                .title("Data jump: " + name)
                .saw(name + " used " + Sys.mb(d) + " in the last day, far more than its usual " + Sys.mb(avg) + " a day.")
                .normal("Often a big update, backup or video. An app quietly sending a lot can also be a spy app uploading.")
                .next("If you didn't use " + name + " much today, check its permissions or uninstall it.")
                .ev("Last 24 hours", Sys.mb(d)).ev("Daily average, week before", Sys.mb(avg));
            if (pk != null && pk.length > 0) b.ev("package", pk[0]);
            out.add(b.build());
        }
        if (spikes == 0) {
            out.add(new AuditFinding.Builder("data:spikes", 15, U).severity(Severity.GOOD).title("No unusual data jumps")
                .saw("No app used far more data today than in the week before.")
                .normal("Yes, steady use is normal.").next("Nothing to do.").build());
        }
        return out;
    }

    private static void add(NetworkStatsManager nsm, int type, long start, long end, Map<Integer, Long> into) {
        NetworkStats st = null;
        try {
            st = nsm.querySummary(type, null, start, end);
            NetworkStats.Bucket b = new NetworkStats.Bucket();
            while (st.hasNextBucket()) {
                st.getNextBucket(b);
                int uid = b.getUid();
                long bytes = b.getRxBytes() + b.getTxBytes();
                Long cur = into.get(uid);
                into.put(uid, (cur == null ? 0L : cur) + bytes);
            }
        } catch (Exception ignored) {
            // Mobile data can be unavailable on Wi-Fi-only devices.
        } finally {
            if (st != null) st.close();
        }
    }

    static String uidName(PackageManager pm, int uid) {
        if (uid == NetworkStats.Bucket.UID_REMOVED) return "Uninstalled apps";
        if (uid == NetworkStats.Bucket.UID_TETHERING) return "Hotspot and tethering";
        if (uid == Process.SYSTEM_UID || uid == 0) return "Android system";
        String[] pk = pm.getPackagesForUid(uid);
        if (pk == null || pk.length == 0) return "App " + uid;
        String l = Apps.label(pm, pk[0]);
        return pk.length > 1 ? l + " (shared)" : l;
    }
}
