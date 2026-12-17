package com.tct.auditor.scan;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import com.tct.auditor.data.Db;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Home Network Map helpers (capabilities 11-14, 31). Every active step on a network waits until you confirm
 * that it's your network, or one you have permission to test. That answer is kept per network, on the phone.
 */
public final class Lan {
    private Lan() {}

    /** The local network the phone is on right now, or null when it isn't on Wi-Fi or a cable. */
    public static final class Net {
        public String ssid;
        public String gateway;
        public String myIp;
        public int prefix;
        public List<String> dns = new ArrayList<String>();
        public String domain;
        public Network network;

        /** A scrambled code for this network, used to remember your "this is my network" answer. */
        public String id() {
            return Ble.shortHash("lan|" + (ssid == null ? "" : ssid) + "|" + gateway + "/" + prefix + "|"
                + (domain == null ? "" : domain) + "|" + dns);
        }

        public String label() {
            return ssid != null ? "\"" + ssid + "\"" : "the network with its router at " + gateway;
        }

        /** Addresses to sweep: the phone's own block of up to 254 neighbours. */
        public List<String> sweepTargets() {
            List<String> out = new ArrayList<String>();
            if (myIp == null) return out;
            String[] p = myIp.split("\\.");
            if (p.length != 4) return out;
            String base = p[0] + "." + p[1] + "." + p[2] + ".";
            for (int i = 1; i <= 254; i++) {
                String ip = base + i;
                if (!ip.equals(myIp)) out.add(ip);
            }
            return out;
        }
    }

    @SuppressWarnings("deprecation")
    public static Net current(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network active = cm.getActiveNetwork();
        if (active == null) return null;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        if (caps == null || !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null;
        LinkProperties lp = cm.getLinkProperties(active);
        if (lp == null) return null;
        Net n = new Net();
        n.network = active;
        for (LinkAddress la : lp.getLinkAddresses()) {
            if (la.getAddress() instanceof Inet4Address) {
                n.myIp = la.getAddress().getHostAddress();
                n.prefix = la.getPrefixLength();
            }
        }
        for (RouteInfo r : lp.getRoutes()) {
            if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address) n.gateway = r.getGateway().getHostAddress();
        }
        for (InetAddress d : lp.getDnsServers()) n.dns.add(d.getHostAddress());
        n.domain = lp.getDomains();
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            && c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try {
                WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo wi = wm.getConnectionInfo();
                String s = wi == null ? null : wi.getSSID();
                if (s != null && !s.contains("unknown ssid")) n.ssid = s.replace("\"", "");
            } catch (Exception ignored) { }
        }
        if (n.myIp == null || n.gateway == null) return null;
        if (!isPrivate(n.myIp)) return null;
        return n;
    }

    /** True for home and office address ranges (10.x, 172.16-31.x, 192.168.x). Nothing else is ever touched. */
    public static boolean isPrivate(String ip) {
        if (ip == null) return false;
        String[] p = ip.split("\\.");
        if (p.length != 4) return false;
        try {
            int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
            return a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** True when the address is in the phone's own block (same first three numbers). */
    public static boolean sameBlock(Net n, String ip) {
        if (n == null || n.myIp == null || ip == null) return false;
        return ip.substring(0, ip.lastIndexOf('.') + 1).equals(n.myIp.substring(0, n.myIp.lastIndexOf('.') + 1));
    }

    public static boolean authorized(Context c, Net n) {
        return n != null && "1".equals(Db.get(c).setting("lan_ok:" + n.id(), "0"));
    }

    public static void authorize(Context c, Net n, boolean yes) {
        if (n == null) return;
        if (yes) Db.get(c).setSetting("lan_ok:" + n.id(), "1");
        else Db.get(c).removeSetting("lan_ok:" + n.id());
    }

    /** The reminder shown before you confirm (capability 31). */
    public static final String REMINDER = "Only check networks you own, or ones the owner has said you may test. "
        + "This tool asks devices on the network to say hello and knocks once on a few common doors (ports). "
        + "It doesn't log in, guess passwords or change anything, but checking someone else's network without "
        + "permission can break their rules or the law.";
}
