package com.tct.auditor.scan;

import android.Manifest;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.ProxyInfo;
import android.net.RouteInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks 15, 16, 17, 18 and 24 for the network you're on right now: Wi-Fi lock type and band, router and
 * DNS, sign-in pages, VPN and proxy, extra security certificates, and the clipboard. Reads settings only;
 * sends nothing over the network.
 */
public final class NetworkSnapshotCheck implements CheckSource {
    private static final Utility U = Utility.WIFI;

    private static final Set<String> KNOWN_DNS = new HashSet<String>(Arrays.asList(
        "8.8.8.8", "8.8.4.4", "1.1.1.1", "1.0.0.1", "9.9.9.9", "149.112.112.112", "208.67.222.222",
        "208.67.220.220", "94.140.14.14", "94.140.15.15", "76.76.2.0", "76.76.10.0"));

    @Override public String name() { return "Your current network"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return true; }
    @Override public Gate gate(Context c) { return Gate.READY; }

    @Override
    @SuppressWarnings("deprecation")
    public List<AuditFinding> run(Context c, Progress p) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network active = cm.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
        LinkProperties lp = active == null ? null : cm.getLinkProperties(active);

        boolean vpn = false;
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) vpn = true;
        }
        boolean onWifi = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        boolean onCell = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);

        p.say("reading the Wi-Fi connection");
        if (onWifi) {
            out.add(wifiLock(c));
        } else {
            out.add(new AuditFinding.Builder("wifi:security", 18, U).severity(Severity.INFO)
                .title("Not on Wi-Fi right now")
                .saw(active == null ? "The phone has no internet connection right now."
                    : onCell ? "The phone is using mobile data, not Wi-Fi." : "The phone isn't on Wi-Fi right now.")
                .normal("Fine. Wi-Fi checks run when you're connected to Wi-Fi.")
                .next("Connect to the Wi-Fi you want to check, then run this again.").build());
        }

        p.say("reading router and name lookup (DNS) settings");
        if (lp != null) out.add(routerAndDns(lp, onWifi));
        if (caps != null) out.add(signIn(caps, onWifi));
        out.add(vpnAndProxy(vpn, lp));

        p.say("looking for extra security certificates");
        out.add(userCertificates());

        out.add(clipboard(c));
        return out;
    }

    @SuppressWarnings("deprecation")
    private AuditFinding wifiLock(Context c) {
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiInfo wi = wm.getConnectionInfo();
        int freq = wi.getFrequency();
        String band = freq >= 5925 ? "6 GHz" : freq >= 4900 ? "5 GHz" : freq >= 2400 ? "2.4 GHz" : "unknown";
        boolean hasLoc = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        String ssid = wi.getSSID();
        if (ssid == null || ssid.contains("unknown ssid")) ssid = null;
        else ssid = ssid.replace("\"", "");

        AuditFinding.Builder b = new AuditFinding.Builder("wifi:security", 18, U)
            .ev("Band", band).ev("Channel frequency (MHz)", freq).ev("Link speed (Mbps)", wi.getLinkSpeed())
            .ev("Signal (dBm)", wi.getRssi());
        if (ssid != null) b.ev("Network name", ssid);
        else if (!hasLoc) b.ev("Network name", "hidden by Android until you allow Location for this app");
        if (Build.VERSION.SDK_INT >= 30) b.ev("Wi-Fi standard", standard(wi.getWifiStandard()));

        String name = ssid == null ? "this Wi-Fi" : "\"" + ssid + "\"";
        if (Build.VERSION.SDK_INT >= 31) {
            int t = wi.getCurrentSecurityType();
            b.ev("Lock type", lockName(t)).title("Wi-Fi lock: " + lockName(t));
            if (t == WifiInfo.SECURITY_TYPE_OPEN) {
                return b.severity(Severity.WARN).saw(name + " has no password, so anyone nearby can see unprotected traffic.")
                    .normal("Common in cafes and hotels, but not safe for private things.")
                    .next("Avoid signing in to accounts here, or turn on a VPN you trust.").build();
            }
            if (t == WifiInfo.SECURITY_TYPE_WEP) {
                return b.severity(Severity.WARN).saw(name + " uses WEP, a lock that can be broken in minutes.")
                    .normal("Not safe. WEP has been outdated for over 15 years.")
                    .next("If it's your router, switch it to WPA2 or WPA3 in the router's settings.").build();
            }
            if (t == WifiInfo.SECURITY_TYPE_OWE) {
                return b.severity(Severity.INFO).saw(name + " has no password but scrambles each person's traffic (Enhanced Open).")
                    .normal("Better than a plain open network, but anyone can still join.")
                    .next("Fine for browsing. Be careful with private things.").build();
            }
            if (t == WifiInfo.SECURITY_TYPE_SAE || t == WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE
                || t == WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT) {
                return b.severity(Severity.GOOD).saw(name + " uses WPA3, the newest Wi-Fi lock, on " + band + ".")
                    .normal("Yes. This is the strongest home Wi-Fi protection.").next("Nothing to do.").build();
            }
            if (t == WifiInfo.SECURITY_TYPE_PSK || t == WifiInfo.SECURITY_TYPE_EAP) {
                return b.severity(Severity.GOOD).saw(name + " uses WPA2 with a password, on " + band + ".")
                    .normal("Yes. WPA2 is still safe with a long password. WPA3 is a little better if your router has it.")
                    .next("If it's your router, use a long password and turn on WPA3 if offered.").build();
            }
            return b.severity(Severity.INFO).saw(name + " uses a lock type this app doesn't recognise.")
                .normal("Unusual, but may be a work or campus setup.").next("Nothing to do unless something else looks off.").build();
        }
        return b.severity(Severity.INFO).title("Wi-Fi connection").confidence(Confidence.HEURISTIC)
            .saw("Connected to " + name + " on " + band + ". This Android version doesn't tell apps the lock type directly.")
            .normal("Run \"Is This Wi-Fi Safe?\" to read the lock type from nearby networks.")
            .next("Allow Location for this app if asked, then run the Wi-Fi tool.").build();
    }

    private static String standard(int s) {
        switch (s) {
            case 4: return "Wi-Fi 4 (802.11n)";
            case 5: return "Wi-Fi 5 (802.11ac)";
            case 6: return "Wi-Fi 6 (802.11ax)";
            case 7: return "802.11ad";
            case 8: return "Wi-Fi 7 (802.11be)";
            case 1: return "Older (802.11a/b/g)";
            default: return "Unknown";
        }
    }

    static String lockName(int t) {
        switch (t) {
            case 0: return "Open (no password)";
            case 1: return "WEP (outdated)";
            case 2: return "WPA2 password";
            case 3: return "WPA2 Enterprise";
            case 4: return "WPA3";
            case 5: case 9: return "WPA3 Enterprise";
            case 6: return "Enhanced Open (OWE)";
            case 7: case 8: return "WAPI";
            case 10: case 11: case 12: return "Passpoint";
            case 13: return "Easy Connect (DPP)";
            default: return "Unknown";
        }
    }

    private AuditFinding routerAndDns(LinkProperties lp, boolean onWifi) {
        String gateway = null;
        for (RouteInfo r : lp.getRoutes()) {
            if (r.isDefaultRoute() && r.getGateway() != null && r.getGateway() instanceof Inet4Address) {
                gateway = r.getGateway().getHostAddress();
            }
        }
        List<String> dns = new ArrayList<String>();
        boolean unusual = false;
        for (InetAddress a : lp.getDnsServers()) {
            String ip = a.getHostAddress();
            dns.add(ip);
            if (!a.isSiteLocalAddress() && !a.isLinkLocalAddress() && !a.isLoopbackAddress()
                && !KNOWN_DNS.contains(ip) && !(ip != null && ip.startsWith("fd")) && a instanceof Inet4Address) {
                unusual = true;
            }
        }
        boolean privateDns = Build.VERSION.SDK_INT >= 28 && lp.isPrivateDnsActive();
        String pdName = Build.VERSION.SDK_INT >= 28 ? lp.getPrivateDnsServerName() : null;
        AuditFinding.Builder b = new AuditFinding.Builder("net:dns", 15, U).title("Router and name lookups (DNS)")
            .ev("Router", gateway == null ? "not found" : gateway).ev("DNS servers", DevicePostureCheck.join(dns))
            .ev("Private DNS", privateDns ? "on" + (pdName != null ? " (" + pdName + ")" : " (automatic)") : "off");
        if (privateDns) {
            return b.severity(Severity.GOOD).saw("Your website lookups are scrambled (Private DNS is on).")
                .normal("Yes. The Wi-Fi owner can't easily see or change which sites you look up.")
                .next("Nothing to do.").build();
        }
        if (unusual) {
            return b.severity(Severity.INFO).confidence(Confidence.HEURISTIC)
                .saw("Website lookups go to " + DevicePostureCheck.join(dns) + ", without scrambling.")
                .normal("Usually your internet provider's servers, which is normal. A hacked router can point these somewhere bad.")
                .next("Turn on Private DNS (Settings > Network > Private DNS > Automatic) for extra safety.").build();
        }
        return b.severity(Severity.INFO).saw("Website lookups go through " + (onWifi ? "your router" : "your network")
                + " without scrambling.")
            .normal("Normal on most networks.")
            .next("For extra privacy, set Private DNS to Automatic in Settings > Network.").build();
    }

    private AuditFinding signIn(NetworkCapabilities caps, boolean onWifi) {
        boolean portal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
        boolean validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        AuditFinding.Builder b = new AuditFinding.Builder("net:signin", 17, U).title("Sign-in page")
            .ev("Sign-in page detected by Android", portal).ev("Internet check passed", validated);
        if (portal) {
            return b.severity(Severity.CHECK).saw("This network wants you to sign in on a web page first.")
                .normal("Normal for hotels, airports and cafes. Fake hotspots use pages like this to steal passwords.")
                .next("Only use the page your phone opens itself. Never type your email or bank password there.").build();
        }
        if (!validated) {
            return b.severity(Severity.CHECK).saw("Android's own internet check didn't pass on this network.")
                .normal("Happens when the internet is down, or when a network blocks or tampers with traffic.")
                .next("If pages look odd or ask for passwords, disconnect and use mobile data.").build();
        }
        return b.severity(Severity.GOOD).saw("No sign-in page, and Android's internet check passed.")
            .normal("Yes. This is what a normal network looks like.").next("Nothing to do.").build();
    }

    private AuditFinding vpnAndProxy(boolean vpn, LinkProperties lp) {
        ProxyInfo proxy = lp == null ? null : lp.getHttpProxy();
        String sysProxy = System.getProperty("http.proxyHost");
        AuditFinding.Builder b = new AuditFinding.Builder("net:vpnproxy", 24, U).title("VPN and proxy")
            .ev("VPN on", vpn);
        if (proxy != null || (sysProxy != null && !sysProxy.isEmpty())) {
            String where = proxy != null ? (proxy.getHost() != null ? proxy.getHost() + ":" + proxy.getPort()
                : String.valueOf(proxy.getPacFileUrl())) : sysProxy;
            b.ev("Proxy", where);
            return b.severity(Severity.WARN).saw("Your web traffic is set to go through a proxy at " + where + ".")
                .normal("Only normal if work or school set it up. A proxy can see and change what you browse.")
                .next("If you didn't set it, open the Wi-Fi network's settings > Advanced > Proxy and set it to None.")
                .build();
        }
        if (vpn) {
            return b.severity(Severity.INFO).saw("A VPN is on.")
                .normal("Good if it's one you chose. A VPN app can see all your traffic, so trust matters.")
                .next("Check which app runs it in Settings > Network > VPN.").build();
        }
        return b.severity(Severity.INFO).saw("No VPN and no proxy.")
            .normal("Normal. On home Wi-Fi you usually don't need a VPN.")
            .next("Consider a trusted VPN on public Wi-Fi.").build();
    }

    private AuditFinding userCertificates() {
        List<String> users = new ArrayList<String>();
        try {
            KeyStore ks = KeyStore.getInstance("AndroidCAStore");
            ks.load(null, null);
            Enumeration<String> e = ks.aliases();
            while (e.hasMoreElements()) {
                String alias = e.nextElement();
                if (alias.startsWith("user:")) {
                    X509Certificate cert = (X509Certificate) ks.getCertificate(alias);
                    users.add(cert == null ? alias : cert.getSubjectX500Principal().getName());
                }
            }
        } catch (Exception ignored) { }
        AuditFinding.Builder b = new AuditFinding.Builder("net:usercerts", 16, U).title("Extra security certificates")
            .ev("User-installed certificates", users.size());
        if (users.isEmpty()) {
            return b.severity(Severity.GOOD).saw("No extra security certificates are installed.")
                .normal("Yes. Only the phone's built-in, trusted ones are used for secure websites.")
                .next("Nothing to do.").build();
        }
        b.ev("Certificates", DevicePostureCheck.join(users));
        return b.severity(Severity.WARN)
            .saw(users.size() + " extra security " + (users.size() == 1 ? "certificate is" : "certificates are")
                + " installed. Whoever made them may be able to read your secure web traffic.")
            .normal("Normal only for work or school phones, or tools you set up yourself.")
            .next("If you don't know why, remove them in Settings > Security > Encryption and credentials > User credentials.")
            .build();
    }

    private AuditFinding clipboard(Context c) {
        boolean has = false;
        String kind = "";
        try {
            ClipboardManager cb = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            has = cb != null && cb.hasPrimaryClip();
            ClipDescription d = has ? cb.getPrimaryClipDescription() : null;
            if (d != null && d.getMimeTypeCount() > 0) kind = d.getMimeType(0);
        } catch (Exception ignored) { }
        AuditFinding.Builder b = new AuditFinding.Builder("net:clipboard", 24, U).title("Clipboard")
            .ev("Something copied", has).ev("How we checked", "Looked only at whether something is there, never at what it is.");
        if (!kind.isEmpty()) b.ev("Type", kind);
        if (has) {
            return b.severity(Severity.INFO).saw("Something is on your clipboard (we didn't look at it).")
                .normal("Normal. Apps you open can read it, so don't leave passwords or codes there.")
                .next("Tap \"Clear clipboard\" in this tool if it holds anything private.").build();
        }
        return b.severity(Severity.GOOD).saw("Your clipboard is empty.").normal("Fine.").next("Nothing to do.").build();
    }
}
