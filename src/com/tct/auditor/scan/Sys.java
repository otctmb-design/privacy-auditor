package com.tct.auditor.scan;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Reads public system properties with the getprop tool. Read-only; nothing is changed. */
final class Sys {
    private Sys() {}

    static String prop(String name) {
        Process p = null;
        try {
            p = new ProcessBuilder("getprop", name).redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line = r.readLine();
            r.close();
            return line == null ? "" : line.trim();
        } catch (Exception e) {
            return "";
        } finally {
            if (p != null) p.destroy();
        }
    }

    static String mb(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f GB", bytes / 1073741824.0);
        return String.format(java.util.Locale.US, "%.0f MB", bytes / 1048576.0);
    }
}
