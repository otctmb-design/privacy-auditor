package com.tct.auditor.scan;

import android.Manifest;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Checks 23, 26 and 27: where your apps came from, apps with strong powers (screen reading, device admin,
 * notification reading), old or debug-build apps, and which apps can use the camera, mic and location.
 * Only reads the app list; nothing is changed.
 */
public final class AppReviewCheck implements CheckSource {
    private static final Utility U = Utility.PHONE;
    private static final int MAX_PER_APP_FINDINGS = 15;

    @Override public String name() { return "App review"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return true; }
    @Override public Gate gate(Context c) { return Gate.READY; }

    @Override
    @SuppressWarnings("deprecation")
    public List<AuditFinding> run(Context c, Progress p) {
        PackageManager pm = c.getPackageManager();
        String self = c.getPackageName();
        p.say("reading your installed apps");
        List<PackageInfo> pkgs = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
        List<AuditFinding> out = new ArrayList<AuditFinding>();

        Set<String> a11y = enabledPackages(Settings.Secure.getString(c.getContentResolver(),
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES));
        Set<String> notif = enabledPackages(safeSecure(c, "enabled_notification_listeners"));
        Set<String> admins = new LinkedHashSet<String>();
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm != null && dpm.getActiveAdmins() != null) {
            for (ComponentName cn : dpm.getActiveAdmins()) admins.add(cn.getPackageName());
        }

        int userApps = 0;
        List<String> sideloaded = new ArrayList<String>();
        Map<String, String> installerOf = new HashMap<String, String>();
        TreeMap<String, List<String>> perms = new TreeMap<String, List<String>>();
        List<String> debuggable = new ArrayList<String>();
        List<String> oldTarget = new ArrayList<String>();
        Map<String, String> labels = new HashMap<String, String>();

        for (PackageInfo pi : pkgs) {
            ApplicationInfo ai = pi.applicationInfo;
            if (ai == null || pi.packageName.equals(self) || Apps.isSystem(ai)) continue;
            userApps++;
            String label = Apps.label(pm, pi.packageName);
            labels.put(pi.packageName, label);
            String inst = Apps.installer(pm, pi.packageName);
            installerOf.put(pi.packageName, inst);
            if (!Apps.fromStore(inst)) sideloaded.add(pi.packageName);
            if ((ai.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) debuggable.add(pi.packageName);
            if (ai.targetSdkVersion > 0 && ai.targetSdkVersion < 23) oldTarget.add(pi.packageName);
            if (pi.requestedPermissions != null && pi.requestedPermissionsFlags != null) {
                for (int i = 0; i < pi.requestedPermissions.length; i++) {
                    if ((pi.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) == 0) continue;
                    String group = group(pi.requestedPermissions[i]);
                    if (group == null) continue;
                    List<String> l = perms.get(group);
                    if (l == null) perms.put(group, l = new ArrayList<String>());
                    if (!l.contains(label)) l.add(label);
                }
            }
        }

        p.say("checking apps with strong powers");
        // Accessibility (screen reading), notification reading and device admin: the usual stalkerware toolkit.
        int perApp = 0;
        for (String pkg : a11y) {
            if (Apps.isSystem(pm, pkg) || pkg.equals(self)) continue;
            boolean side = sideloaded.contains(pkg);
            out.add(power(pm, "a11y", pkg, side, "can read your screen and tap for you (accessibility)",
                "Normal for password managers, screen readers and some launchers. Spy apps use it too.",
                "If you don't recognise it, turn it off in Settings > Accessibility, then uninstall it."));
            if (++perApp >= MAX_PER_APP_FINDINGS) break;
        }
        for (String pkg : notif) {
            if (Apps.isSystem(pm, pkg) || pkg.equals(self)) continue;
            boolean side = sideloaded.contains(pkg);
            out.add(power(pm, "notif", pkg, side, "can read all your notifications, including message previews",
                "Normal for smartwatch, car and some chat apps. Spy apps use it to read messages.",
                "If you don't recognise it, turn it off in Settings > Notifications > Device and app notifications."));
        }
        for (String pkg : admins) {
            if (Apps.isSystem(pm, pkg) || pkg.equals(self)) continue;
            boolean side = sideloaded.contains(pkg);
            out.add(power(pm, "admin", pkg, side, "is a device admin app (it can lock or wipe the phone and resist removal)",
                "Normal for work or school phone management. Rare otherwise.",
                "If it's not from work or school, remove it in Settings > Security > Device admin apps, then uninstall it."));
        }

        p.say("checking where your apps came from");
        int shown = 0;
        for (String pkg : sideloaded) {
            if (shown++ >= MAX_PER_APP_FINDINGS) break;
            boolean strong = a11y.contains(pkg) || notif.contains(pkg) || admins.contains(pkg);
            out.add(new AuditFinding.Builder("app:sideload:" + pkg, 23, U)
                .severity(strong ? Severity.WARN : Severity.CHECK)
                .title("App not from an app store: " + labels.get(pkg))
                .saw(labels.get(pkg) + " was installed from " + Apps.installerName(pm, installerOf.get(pkg)) + "."
                    + (strong ? " It also has strong powers on this phone." : ""))
                .normal("Fine if you installed it yourself, like a beta or a file a friend sent. "
                    + "Spy apps are often put on phones this way.")
                .next("If you don't remember installing it, uninstall it in Settings > Apps.")
                .ev("package", pkg).ev("Installed by", installerOf.get(pkg) == null ? "unknown" : installerOf.get(pkg))
                .build());
        }
        if (sideloaded.size() > MAX_PER_APP_FINDINGS) {
            out.add(new AuditFinding.Builder("app:sideload:more", 23, U).severity(Severity.CHECK)
                .title("More apps not from an app store")
                .saw((sideloaded.size() - MAX_PER_APP_FINDINGS) + " more apps came from outside an app store.")
                .normal("Common for people who test apps. Worth a look otherwise.")
                .next("Look through Settings > Apps for anything you don't recognise.")
                .ev("Packages", DevicePostureCheck.join(sideloaded.subList(MAX_PER_APP_FINDINGS, sideloaded.size())))
                .build());
        }
        out.add(new AuditFinding.Builder("app:summary", 23, U)
            .severity(sideloaded.isEmpty() ? Severity.GOOD : Severity.INFO)
            .title("Apps you installed")
            .saw(userApps + " apps you installed. " + (sideloaded.isEmpty() ? "All came from an app store."
                : sideloaded.size() + " came from outside an app store."))
            .normal("Apps from an app store are checked before you get them. Others are not.")
            .next(sideloaded.isEmpty() ? "Nothing to do." : "Look over the apps listed as not from an app store.")
            .ev("Installed apps (not built in)", userApps).build());

        p.say("checking camera, microphone and location access");
        out.add(permFinding(perms, "camera", "the camera", Severity.INFO));
        out.add(permFinding(perms, "mic", "the microphone", Severity.INFO));
        out.add(permFinding(perms, "location", "your location", Severity.INFO));
        out.add(permFinding(perms, "bglocation", "your location all the time, even when closed", Severity.CHECK));
        out.add(permFinding(perms, "sms", "your text messages", Severity.CHECK));

        for (String pkg : debuggable) {
            out.add(new AuditFinding.Builder("app:debug:" + pkg, 26, U).severity(Severity.CHECK)
                .title("Test version of an app: " + labels.get(pkg))
                .saw(labels.get(pkg) + " is a test (debug) build.")
                .normal("Normal for apps you or a friend are building. Store apps never ship like this.")
                .next("Keep it only if you know where it came from.").ev("package", pkg).build());
        }
        for (String pkg : oldTarget) {
            out.add(new AuditFinding.Builder("app:old:" + pkg, 26, U).severity(Severity.CHECK)
                .title("Very old app: " + labels.get(pkg))
                .saw(labels.get(pkg) + " was made for Android 5 or older, so it got its permissions without asking.")
                .normal("Usually an abandoned app. Old apps skip today's permission prompts.")
                .next("Uninstall it if you don't use it, or check its permissions in Settings > Apps.")
                .ev("package", pkg).build());
        }
        return out;
    }

    private static AuditFinding power(PackageManager pm, String kind, String pkg, boolean sideloaded, String what,
                                      String normal, String next) {
        String label = Apps.label(pm, pkg);
        return new AuditFinding.Builder("app:" + kind + ":" + pkg, 23, U)
            .severity(sideloaded ? Severity.WARN : Severity.CHECK)
            .confidence(Confidence.CONFIRMED)
            .title(label + " " + (kind.equals("a11y") ? "can read your screen" : kind.equals("notif")
                ? "can read your notifications" : "is a device admin"))
            .saw(label + " " + what + "." + (sideloaded ? " It did not come from an app store." : ""))
            .normal(normal).next(next).ev("package", pkg).build();
    }

    private static AuditFinding permFinding(Map<String, List<String>> perms, String key, String what, Severity ifAny) {
        List<String> apps = perms.get(key);
        if (apps == null) apps = Collections.emptyList();
        List<String> sorted = new ArrayList<String>(apps);
        Collections.sort(sorted, String.CASE_INSENSITIVE_ORDER);
        AuditFinding.Builder b = new AuditFinding.Builder("perm:" + key, 27, U)
            .title("Apps that can use " + what);
        if (sorted.isEmpty()) {
            return b.severity(Severity.GOOD).saw("None of the apps you installed can use " + what + ".")
                .normal("Fine.").next("Nothing to do.").build();
        }
        b.ev("Apps", DevicePostureCheck.join(sorted));
        return b.severity(ifAny).saw(sorted.size() + (sorted.size() == 1 ? " app" : " apps") + " you installed can use "
                + what + ": " + preview(sorted) + ".")
            .normal("Expected for apps that need it, like a camera or maps app. Odd for a flashlight or a game.")
            .next("Remove access you don't want in Settings > Security and privacy > Privacy > Permission manager.")
            .build();
    }

    private static String preview(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size() && i < 5; i++) {
            if (i > 0) sb.append(", ");
            sb.append(l.get(i));
        }
        if (l.size() > 5) sb.append(" and ").append(l.size() - 5).append(" more");
        return sb.toString();
    }

    private static String group(String perm) {
        if (Manifest.permission.CAMERA.equals(perm)) return "camera";
        if (Manifest.permission.RECORD_AUDIO.equals(perm)) return "mic";
        if (Manifest.permission.ACCESS_FINE_LOCATION.equals(perm) || Manifest.permission.ACCESS_COARSE_LOCATION.equals(perm)) return "location";
        if (Manifest.permission.ACCESS_BACKGROUND_LOCATION.equals(perm)) return "bglocation";
        if (Manifest.permission.READ_SMS.equals(perm) || Manifest.permission.RECEIVE_SMS.equals(perm)) return "sms";
        return null;
    }

    private static String safeSecure(Context c, String key) {
        try {
            return Settings.Secure.getString(c.getContentResolver(), key);
        } catch (Exception e) {
            return null;
        }
    }

    /** "pkg/cls:pkg2/cls2" to a set of package names. */
    static Set<String> enabledPackages(String s) {
        Set<String> out = new LinkedHashSet<String>();
        if (s == null || s.isEmpty()) return out;
        for (String part : s.split(":")) {
            int slash = part.indexOf('/');
            String pkg = slash > 0 ? part.substring(0, slash) : part;
            if (!pkg.isEmpty()) out.add(pkg);
        }
        return out;
    }
}
