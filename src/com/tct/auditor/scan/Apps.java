package com.tct.auditor.scan;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Small helpers for reading installed apps (needs QUERY_ALL_PACKAGES on Android 11+). */
final class Apps {
    private Apps() {}

    /** App stores we treat as normal install sources. */
    static final Set<String> STORES = new HashSet<String>(Arrays.asList(
        "com.android.vending", "com.google.android.packageinstaller.store", "com.sec.android.app.samsungapps",
        "com.amazon.venezia", "com.huawei.appmarket", "com.xiaomi.market", "com.xiaomi.mipicks",
        "com.oppo.market", "com.heytap.market", "com.bbk.appstore", "org.fdroid.fdroid",
        "com.aurora.store", "com.google.android.feedback"));

    static String label(PackageManager pm, String pkg) {
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence l = pm.getApplicationLabel(ai);
            return l == null ? pkg : l.toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    static boolean isSystem(ApplicationInfo ai) {
        return (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    }

    static boolean isSystem(PackageManager pm, String pkg) {
        try {
            return isSystem(pm.getApplicationInfo(pkg, 0));
        } catch (Exception e) {
            return false;
        }
    }

    /** The app that installed this one, or null when Android doesn't know (installed from a file or a computer). */
    @SuppressWarnings("deprecation")
    static String installer(PackageManager pm, String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                InstallSourceInfo s = pm.getInstallSourceInfo(pkg);
                String i = s.getInstallingPackageName();
                return i;
            }
            return pm.getInstallerPackageName(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean fromStore(String installer) {
        return installer != null && STORES.contains(installer);
    }

    static String installerName(PackageManager pm, String installer) {
        if (installer == null) return "a file or a computer (no app store)";
        return label(pm, installer) + " (" + installer + ")";
    }
}
