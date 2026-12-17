package com.tct.auditor.scan;

import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.io.File;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;

/** Checks 21, 22 and 25: Android version and patch, key storage, screen lock, root/unlock signs, developer options. */
public final class DevicePostureCheck implements CheckSource {
    private static final Utility U = Utility.PHONE;

    @Override public String name() { return "Phone security basics"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return true; }
    @Override public Gate gate(Context c) { return Gate.READY; }

    @Override
    public List<AuditFinding> run(Context c, Progress p) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        p.say("reading Android version and security update");
        out.add(androidVersion());
        out.add(patch());
        out.add(screenLock(c));
        out.add(encryption(c));
        p.say("checking the phone's key storage");
        out.add(keyStorage(c));
        p.say("looking for root and unlock signs");
        out.add(root(c));
        out.add(bootloader());
        p.say("checking developer settings");
        out.add(devOptions(c));
        out.add(usbDebugging(c));
        return out;
    }

    private AuditFinding androidVersion() {
        int sdk = Build.VERSION.SDK_INT;
        AuditFinding.Builder b = new AuditFinding.Builder("phone:android", 21, U)
            .title("Android " + Build.VERSION.RELEASE)
            .ev("Android", Build.VERSION.RELEASE).ev("API level", sdk)
            .ev("Phone", Build.MANUFACTURER + " " + Build.MODEL);
        if (sdk >= 33) {
            return b.severity(Severity.GOOD).saw("Your phone runs Android " + Build.VERSION.RELEASE + ".")
                .normal("This is a recent version with current privacy protections.")
                .next("Nothing to do. Keep installing system updates.").build();
        }
        if (sdk >= 30) {
            return b.severity(Severity.INFO).saw("Your phone runs Android " + Build.VERSION.RELEASE + ".")
                .normal("A few years old but still common. Some makers have stopped updating it.")
                .next("Check Settings > System > Software update for a newer version.").build();
        }
        return b.severity(Severity.CHECK).saw("Your phone runs Android " + Build.VERSION.RELEASE + ", which is old.")
            .normal("Phones this old usually no longer get security fixes.")
            .next("If no update is offered, avoid banking and private chats on this phone, or plan a newer phone.")
            .build();
    }

    private AuditFinding patch() {
        String sp = Build.VERSION.SECURITY_PATCH;
        AuditFinding.Builder b = new AuditFinding.Builder("phone:patch", 21, U).title("Security update date")
            .ev("Security patch", sp);
        long ageDays = -1;
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(sp);
            ageDays = (System.currentTimeMillis() - d.getTime()) / 86400000L;
        } catch (Exception ignored) { }
        if (ageDays < 0) {
            return b.severity(Severity.INFO).confidence(Confidence.HEURISTIC)
                .saw("The phone didn't report a readable security update date.")
                .normal("Some phones report it in an unusual way.")
                .next("Look in Settings > About phone > Android version > Security update.").build();
        }
        String month = new SimpleDateFormat("MMMM yyyy", Locale.US).format(new Date(System.currentTimeMillis() - ageDays * 86400000L));
        b.ev("Age in days", ageDays);
        if (ageDays <= 90) {
            return b.severity(Severity.GOOD).saw("Your latest security update is from " + month + ".")
                .normal("Up to date. Most phones get one every one to three months.")
                .next("Nothing to do.").build();
        }
        if (ageDays <= 180) {
            return b.severity(Severity.CHECK).saw("Your latest security update is from " + month + ", a few months old.")
                .normal("A bit behind. Your phone maker may have a newer one waiting.")
                .next("Open Settings > System > Software update and install anything offered.").build();
        }
        return b.severity(Severity.WARN).saw("Your latest security update is from " + month + ", over six months old.")
            .normal("Not normal for a supported phone. Known security holes may be open.")
            .next("Install any waiting update now. If none comes, the phone may be out of support.").build();
    }

    private AuditFinding screenLock(Context c) {
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        boolean secure = km != null && km.isDeviceSecure();
        AuditFinding.Builder b = new AuditFinding.Builder("phone:screenlock", 25, U).title("Screen lock")
            .ev("Device secure", secure);
        if (secure) {
            return b.severity(Severity.GOOD).saw("A PIN, pattern or password protects this phone.")
                .normal("Yes. This is the most important protection a phone has.")
                .next("Nothing to do. Don't share the code with others.").build();
        }
        return b.severity(Severity.WARN).saw("This phone has no PIN, pattern or password.")
            .normal("Not safe. Anyone who picks up the phone can open everything, and install spy apps.")
            .next("Set one in Settings > Security > Screen lock.").build();
    }

    private AuditFinding encryption(Context c) {
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        int st = dpm == null ? -1 : dpm.getStorageEncryptionStatus();
        boolean on = st == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE
            || st == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER
            || st == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY;
        AuditFinding.Builder b = new AuditFinding.Builder("phone:encryption", 21, U).title("Storage encryption")
            .ev("Encryption status code", st);
        if (on) {
            return b.severity(Severity.GOOD).saw("The phone's storage is encrypted.")
                .normal("Yes. A thief can't read your files without your screen lock code.")
                .next("Nothing to do.").build();
        }
        return b.severity(Severity.CHECK).confidence(Confidence.HEURISTIC)
            .saw("The phone didn't confirm that its storage is encrypted.")
            .normal("Most phones since Android 7 encrypt by default, so this is unusual.")
            .next("Look in Settings > Security > Encryption, and make sure a screen lock is set.").build();
    }

    private AuditFinding keyStorage(Context c) {
        PackageManager pm = c.getPackageManager();
        boolean strongbox = Build.VERSION.SDK_INT >= 28 && pm.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE);
        String level = "unknown";
        boolean hardware = false;
        String alias = "auditor_probe_key";
        try {
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            SecretKey key = kg.generateKey();
            SecretKeyFactory f = SecretKeyFactory.getInstance(key.getAlgorithm(), "AndroidKeyStore");
            KeyInfo info = (KeyInfo) f.getKeySpec(key, KeyInfo.class);
            if (Build.VERSION.SDK_INT >= 31) {
                int sl = info.getSecurityLevel();
                hardware = sl == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT || sl == KeyProperties.SECURITY_LEVEL_STRONGBOX;
                level = sl == KeyProperties.SECURITY_LEVEL_STRONGBOX ? "StrongBox chip"
                    : sl == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ? "Secure area of the processor (TEE)"
                    : sl == KeyProperties.SECURITY_LEVEL_SOFTWARE ? "Software only" : "Unknown (" + sl + ")";
            } else {
                hardware = isInside(info);
                level = hardware ? "Secure hardware" : "Software only";
            }
        } catch (Exception e) {
            level = "Couldn't test (" + e.getClass().getSimpleName() + ")";
        } finally {
            try {
                KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
                ks.load(null);
                ks.deleteEntry(alias);
            } catch (Exception ignored) { }
        }
        AuditFinding.Builder b = new AuditFinding.Builder("phone:keystore", 21, U).title("Secure key storage")
            .ev("Key storage", level).ev("StrongBox chip", strongbox)
            .ev("How we checked", "Made a throwaway key, read where Android keeps it, then deleted it.");
        if (hardware) {
            return b.severity(Severity.GOOD)
                .saw("Passwords and fingerprints are protected by secure hardware" + (strongbox ? ", including a separate security chip." : "."))
                .normal("Yes. This is what modern phones should have.")
                .next("Nothing to do.").build();
        }
        return b.severity(Severity.CHECK).confidence(Confidence.HEURISTIC)
            .saw("We couldn't confirm that the phone keeps secret keys in secure hardware.")
            .normal("Unusual on recent phones. It can happen on very cheap or modified phones.")
            .next("No action needed unless you also see root or unlock signs.").build();
    }

    @SuppressWarnings("deprecation")
    private static boolean isInside(KeyInfo info) {
        return info.isInsideSecureHardware();
    }

    private static final String[] SU_PATHS = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
        "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su", "/system/app/Superuser.apk",
        "/data/adb/magisk", "/data/adb/ksu"};
    private static final String[] ROOT_APPS = {"com.topjohnwu.magisk", "eu.chainfire.supersu", "me.weishu.kernelsu",
        "com.noshufou.android.su", "com.koushikdutta.superuser", "io.github.huskydg.magisk", "io.github.vvb2060.magisk"};

    private AuditFinding root(Context c) {
        List<String> signs = new ArrayList<String>();
        for (String path : SU_PATHS) {
            try {
                if (new File(path).exists()) signs.add("file " + path);
            } catch (Exception ignored) { }
        }
        PackageManager pm = c.getPackageManager();
        for (String pkg : ROOT_APPS) {
            try {
                pm.getPackageInfo(pkg, 0);
                signs.add("app " + pkg);
            } catch (Exception ignored) { }
        }
        String tags = Build.TAGS == null ? "" : Build.TAGS;
        if (tags.contains("test-keys")) signs.add("system signed with test keys");
        if ("1".equals(Sys.prop("ro.debuggable"))) signs.add("system build is debuggable");
        AuditFinding.Builder b = new AuditFinding.Builder("phone:root", 22, U).title("Root signs")
            .confidence(Confidence.HEURISTIC).ev("Build tags", tags)
            .ev("How we checked", "Looked for well-known root files and apps. Nothing was run or changed.");
        if (signs.isEmpty()) {
            return b.severity(Severity.GOOD).saw("No signs that this phone is rooted.")
                .normal("Yes. Root gives apps full control, so not having it is safer.")
                .next("Nothing to do. Well-hidden root tools can still escape this check.").build();
        }
        b.ev("Signs found", join(signs));
        return b.severity(Severity.WARN).saw("This phone shows signs of being rooted (" + signs.size() + " found).")
            .normal("Only normal if you rooted it on purpose. Root lets apps get around Android's protections.")
            .next("If you didn't do this, back up your photos and reset the phone from Settings.").build();
    }

    private AuditFinding bootloader() {
        String state = Sys.prop("ro.boot.verifiedbootstate");
        String locked = Sys.prop("ro.boot.flash.locked");
        AuditFinding.Builder b = new AuditFinding.Builder("phone:bootloader", 22, U).title("Startup protection")
            .confidence(Confidence.HEURISTIC).ev("Verified boot state", state.isEmpty() ? "not reported" : state)
            .ev("Flash locked", locked.isEmpty() ? "not reported" : locked);
        if ("orange".equals(state) || "0".equals(locked)) {
            return b.severity(Severity.WARN).saw("The phone's startup lock (bootloader) is unlocked.")
                .normal("Only normal if you unlocked it on purpose. It lets someone install a changed system.")
                .next("If you didn't unlock it, reset the phone and ask the maker or store to re-lock it.").build();
        }
        if ("yellow".equals(state)) {
            return b.severity(Severity.CHECK).saw("The phone starts a system signed with a custom key.")
                .normal("Normal for custom systems like GrapheneOS or CalyxOS. Unusual otherwise.")
                .next("If you didn't install a custom system, ask the seller about it.").build();
        }
        if ("green".equals(state)) {
            return b.severity(Severity.GOOD).saw("The phone checks its system for changes each time it starts.")
                .normal("Yes. This is the normal, locked state.")
                .next("Nothing to do.").build();
        }
        return b.severity(Severity.INFO).saw("The phone didn't say whether its startup lock is on.")
            .normal("Some phones hide this from apps.")
            .next("Nothing to do.").build();
    }

    private AuditFinding devOptions(Context c) {
        int on = Settings.Global.getInt(c.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0);
        AuditFinding.Builder b = new AuditFinding.Builder("phone:devopts", 25, U).title("Developer options")
            .ev("development_settings_enabled", on);
        if (on == 1) {
            return b.severity(Severity.CHECK).saw("Developer options are turned on.")
                .normal("Fine if you use them. They make it easier for someone with your phone to change it.")
                .next("If you don't use them, turn them off at the top of Settings > System > Developer options.").build();
        }
        return b.severity(Severity.GOOD).saw("Developer options are off.")
            .normal("Yes. This is the normal setting.").next("Nothing to do.").build();
    }

    private AuditFinding usbDebugging(Context c) {
        int adb = Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0);
        int wifiAdb = 0;
        try {
            wifiAdb = Settings.Global.getInt(c.getContentResolver(), "adb_wifi_enabled", 0);
        } catch (Exception ignored) { }
        AuditFinding.Builder b = new AuditFinding.Builder("phone:adb", 25, U).title("USB and wireless debugging")
            .ev("adb_enabled", adb).ev("adb_wifi_enabled", wifiAdb);
        if (wifiAdb == 1) {
            return b.severity(Severity.WARN).saw("Wireless debugging is on.")
                .normal("Only normal while you're using it. A paired computer on the same Wi-Fi can control the phone.")
                .next("Turn it off in Settings > System > Developer options > Wireless debugging.").build();
        }
        if (adb == 1) {
            return b.severity(Severity.CHECK).saw("USB debugging is on.")
                .normal("Fine while you're using it. A computer you've approved can install apps and read data.")
                .next("Turn it off in Developer options when you're done, and revoke old computers there.").build();
        }
        return b.severity(Severity.GOOD).saw("USB and wireless debugging are off.")
            .normal("Yes. This is the normal setting.").next("Nothing to do.").build();
    }

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(s);
        }
        return sb.toString();
    }
}
