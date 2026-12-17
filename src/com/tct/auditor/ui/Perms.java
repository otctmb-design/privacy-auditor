package com.tct.auditor.ui;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.List;

/** Runtime permission helpers (capability 32). */
public final class Perms {
    private Perms() {}

    public static boolean has(Context c, String... perms) {
        for (String p : perms) {
            if (c.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    public static void request(Activity a, String[] perms) {
        List<String> missing = new ArrayList<String>();
        for (String p : perms) if (a.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        if (!missing.isEmpty()) a.requestPermissions(missing.toArray(new String[0]), 7);
    }
}
