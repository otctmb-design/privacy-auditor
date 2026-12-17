package com.tct.auditor.scan;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Capability 13: a tiny reader for local "network services" announcements (mDNS / DNS-SD), the same thing
 * printers, speakers and TVs use to show up in your phone's cast and print menus. Only builds a question and
 * reads answers; it never announces anything about your phone.
 */
public final class Mdns {
    private Mdns() {}

    public static final String[] TYPES = {
        "_services._dns-sd._udp.local", "_http._tcp.local", "_ipp._tcp.local", "_ipps._tcp.local", "_printer._tcp.local",
        "_pdl-datastream._tcp.local", "_airplay._tcp.local", "_raop._tcp.local", "_googlecast._tcp.local",
        "_spotify-connect._tcp.local", "_hap._tcp.local", "_smb._tcp.local", "_ssh._tcp.local", "_sftp-ssh._tcp.local",
        "_workstation._tcp.local", "_device-info._tcp.local", "_companion-link._tcp.local", "_matter._tcp.local",
        "_matterc._udp.local", "_rtsp._tcp.local", "_amzn-wplay._tcp.local", "_sonos._tcp.local", "_androidtvremote2._tcp.local",
        "_meshcop._udp.local", "_homekit._tcp.local", "_daap._tcp.local", "_scanner._tcp.local", "_uscan._tcp.local",
    };

    /** Builds one query asking for every type in the list, with "please answer me directly" set. */
    public static byte[] query(String[] names) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0); b.write(0);          // id
        b.write(0); b.write(0);          // flags: standard query
        b.write(names.length >> 8); b.write(names.length & 0xFF);
        for (int i = 0; i < 6; i++) b.write(0);
        for (String n : names) {
            for (String label : n.split("\\.")) {
                byte[] l = label.getBytes();
                b.write(l.length);
                b.write(l, 0, l.length);
            }
            b.write(0);
            b.write(0); b.write(12);     // PTR
            b.write(0x80); b.write(1);   // class IN, unicast response wanted
        }
        return b.toByteArray();
    }

    /** One record from an answer. */
    public static final class Rec {
        public String name;
        public int type;
        public String target;    // PTR, SRV target
        public int port;         // SRV
        public String ipv4;      // A
        public Map<String, String> txt = new LinkedHashMap<String, String>();
    }

    /** Reads every record in a reply packet. Bad packets give an empty list. */
    public static List<Rec> parse(byte[] p, int len) {
        List<Rec> out = new ArrayList<Rec>();
        try {
            int qd = u16(p, 4), an = u16(p, 6), ns = u16(p, 8), ar = u16(p, 10);
            int[] pos = {12};
            for (int i = 0; i < qd; i++) {
                readName(p, pos, len);
                pos[0] += 4;
            }
            int total = an + ns + ar;
            for (int i = 0; i < total && pos[0] < len; i++) {
                Rec r = new Rec();
                r.name = readName(p, pos, len);
                r.type = u16(p, pos[0]);
                int rdlen = u16(p, pos[0] + 8);
                int start = pos[0] + 10;
                if (start + rdlen > len) break;
                if (r.type == 12) {
                    int[] q = {start};
                    r.target = readName(p, q, len);
                } else if (r.type == 33 && rdlen >= 7) {
                    r.port = u16(p, start + 4);
                    int[] q = {start + 6};
                    r.target = readName(p, q, len);
                } else if (r.type == 1 && rdlen == 4) {
                    r.ipv4 = (p[start] & 0xFF) + "." + (p[start + 1] & 0xFF) + "." + (p[start + 2] & 0xFF) + "." + (p[start + 3] & 0xFF);
                } else if (r.type == 16) {
                    int q = start;
                    while (q < start + rdlen) {
                        int l = p[q] & 0xFF;
                        if (q + 1 + l > start + rdlen) break;
                        String kv = new String(p, q + 1, l, "UTF-8");
                        int eq = kv.indexOf('=');
                        if (eq > 0) r.txt.put(kv.substring(0, eq).toLowerCase(), kv.substring(eq + 1));
                        q += 1 + l;
                    }
                }
                pos[0] = start + rdlen;
                out.add(r);
            }
        } catch (Exception ignored) {
            // A malformed packet: keep what was read.
        }
        return out;
    }

    private static int u16(byte[] p, int i) {
        return ((p[i] & 0xFF) << 8) | (p[i + 1] & 0xFF);
    }

    private static String readName(byte[] p, int[] pos, int len) throws Exception {
        StringBuilder sb = new StringBuilder();
        int i = pos[0];
        boolean jumped = false;
        int guard = 0;
        while (true) {
            if (i >= len || ++guard > 64) throw new Exception("bad name");
            int l = p[i] & 0xFF;
            if (l == 0) {
                if (!jumped) pos[0] = i + 1;
                break;
            }
            if ((l & 0xC0) == 0xC0) {
                int ptr = ((l & 0x3F) << 8) | (p[i + 1] & 0xFF);
                if (!jumped) pos[0] = i + 2;
                jumped = true;
                i = ptr;
                continue;
            }
            if (sb.length() > 0) sb.append('.');
            sb.append(new String(p, i + 1, l, "UTF-8"));
            i += 1 + l;
        }
        return sb.toString();
    }

    /** "Living Room TV._googlecast._tcp.local" -> "Living Room TV". */
    public static String instanceLabel(String name) {
        if (name == null) return null;
        int k = name.indexOf("._");
        return k > 0 ? name.substring(0, k) : name;
    }

    /** "_googlecast._tcp.local" inside an instance name -> "_googlecast". */
    public static String serviceOf(String name) {
        if (name == null) return null;
        int k = name.indexOf("._");
        String rest = k >= 0 ? name.substring(k + 1) : name;
        int dot = rest.indexOf('.');
        return dot > 0 ? rest.substring(0, dot) : rest;
    }

    /** Plain words for a service type. */
    public static String plain(String svc) {
        if (svc == null) return "a service";
        if (svc.startsWith("_ipp") || svc.equals("_printer") || svc.equals("_pdl-datastream")) return "printing";
        if (svc.equals("_scanner") || svc.equals("_uscan")) return "scanning";
        if (svc.equals("_googlecast")) return "Google Cast (TV or speaker)";
        if (svc.equals("_airplay") || svc.equals("_raop")) return "AirPlay (Apple TV or speaker)";
        if (svc.equals("_spotify-connect")) return "Spotify Connect speaker";
        if (svc.equals("_hap") || svc.equals("_homekit")) return "Apple Home smart-home gadget";
        if (svc.equals("_matter") || svc.equals("_matterc") || svc.equals("_meshcop")) return "Matter or Thread smart-home gadget";
        if (svc.equals("_smb")) return "shared files (SMB)";
        if (svc.equals("_ssh") || svc.equals("_sftp-ssh")) return "remote login (SSH)";
        if (svc.equals("_http")) return "a web settings page";
        if (svc.equals("_rtsp")) return "camera or video stream";
        if (svc.equals("_amzn-wplay")) return "Amazon Fire TV";
        if (svc.equals("_sonos")) return "Sonos speaker";
        if (svc.equals("_androidtvremote2")) return "Android or Google TV";
        if (svc.equals("_companion-link")) return "Apple device";
        if (svc.equals("_workstation") || svc.equals("_device-info")) return "computer";
        if (svc.equals("_daap")) return "music library sharing";
        return svc.replace("_", "");
    }
}
