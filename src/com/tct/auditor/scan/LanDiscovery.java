package com.tct.auditor.scan;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Capabilities 11-13: finds devices on your own network by asking them to say hello (ping), listening for their
 * service announcements (mDNS) and smart-device announcements (SSDP / UPnP). Runs only after you confirm the
 * network is yours. Only ever talks to private home addresses in the phone's own block.
 */
public final class LanDiscovery {
    private LanDiscovery() {}

    /** One device on the network, with everything the app could learn about it. */
    public static final class Device {
        public final String ip;
        public String hostname;
        public String friendly;
        public String maker;
        public String model;
        public boolean router;
        public boolean answeredPing;
        public boolean upnpGateway;
        public final Set<String> services = new LinkedHashSet<String>();
        public final Set<String> notes = new LinkedHashSet<String>();
        /** Filled by the open-door check: port -> what answered. */
        public final Map<Integer, String> openPorts = new LinkedHashMap<Integer, String>();

        Device(String ip) {
            this.ip = ip;
        }

        /** Best plain name for the list. */
        public String name() {
            if (router) return "Your router" + (maker != null ? " (" + maker + ")" : "");
            if (friendly != null) return friendly;
            if (model != null) return (maker != null && !model.toLowerCase(Locale.US).contains(maker.toLowerCase(Locale.US)) ? maker + " " : "") + model;
            if (hostname != null) return hostname;
            if (maker != null) return maker + " device";
            String t = typeGuess();
            return t != null ? "Unnamed " + t : "Unnamed device";
        }

        /** Stable key for "what changed", so a device keeps its identity when its address changes. */
        public String key() {
            if (router) return "router";
            String n = friendly != null ? friendly : model != null ? model : hostname;
            return n != null ? n.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", "-") : "ip-" + ip;
        }

        public boolean named() {
            return router || friendly != null || model != null || hostname != null || maker != null;
        }

        /** What kind of device this probably is, from the services it offers. */
        public String typeGuess() {
            if (router) return "router";
            for (String s : services) {
                if (s.startsWith("_ipp") || s.equals("_printer") || s.equals("_pdl-datastream")) return "printer";
                if (s.equals("_googlecast") || s.equals("_androidtvremote2") || s.equals("_amzn-wplay")) return "TV or streaming stick";
                if (s.equals("_airplay")) return "Apple TV or AirPlay speaker";
                if (s.equals("_raop") || s.equals("_spotify-connect") || s.equals("_sonos")) return "speaker";
                if (s.equals("_hap") || s.equals("_matter") || s.equals("_matterc") || s.equals("_homekit")) return "smart-home gadget";
                if (s.equals("_rtsp")) return "camera";
                if (s.equals("_smb") || s.equals("_workstation")) return "computer";
                if (s.equals("_companion-link")) return "Apple device";
            }
            if (openPorts.containsKey(554)) return "camera";
            if (openPorts.containsKey(9100)) return "printer";
            if (openPorts.containsKey(3389) || openPorts.containsKey(445)) return "computer";
            return null;
        }
    }

    /** Result of one discovery, kept briefly so the open-door check can reuse it. */
    public static final class Result {
        public final String netId;
        public final long time;
        public final Map<String, Device> devices;
        public int mdnsReplies;
        public int ssdpReplies;

        Result(String netId, long time, Map<String, Device> devices) {
            this.netId = netId;
            this.time = time;
            this.devices = devices;
        }
    }

    private static Result last;

    /** Reuses a discovery from the last 15 minutes on the same network, if there is one. */
    public static synchronized Result recent(Lan.Net n) {
        if (last != null && n != null && last.netId.equals(n.id()) && System.currentTimeMillis() - last.time < 15 * 60000L) return last;
        return null;
    }

    public static Result run(Context c, Lan.Net n, CheckSource.Progress p) throws InterruptedException {
        final Map<String, Device> devices = new LinkedHashMap<String, Device>();
        Device gw = new Device(n.gateway);
        gw.router = true;
        devices.put(n.gateway, gw);

        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiManager.MulticastLock lock = wm == null ? null : wm.createMulticastLock("auditor");
        int mdnsCount = 0, ssdpCount = 0;
        try {
            if (lock != null) {
                lock.setReferenceCounted(false);
                lock.acquire();
            }
            p.say("listening for service announcements");
            mdnsCount = mdns(n, devices);
            p.say("listening for smart-device announcements");
            List<String[]> ssdp = ssdp(n, devices);
            ssdpCount = ssdp.size();
            p.say("reading smart-device descriptions");
            describe(n, ssdp, devices);
        } finally {
            if (lock != null && lock.isHeld()) lock.release();
        }
        p.say("asking each address on your network to say hello");
        sweep(n, devices);
        for (Device d : devices.values()) guessMaker(d);

        Result r = new Result(n.id(), System.currentTimeMillis(), devices);
        r.mdnsReplies = mdnsCount;
        r.ssdpReplies = ssdpCount;
        synchronized (LanDiscovery.class) {
            last = r;
        }
        return r;
    }

    private static Device dev(Map<String, Device> m, String ip) {
        synchronized (m) {
            Device d = m.get(ip);
            if (d == null) m.put(ip, d = new Device(ip));
            return d;
        }
    }

    private static DatagramSocket socket(Lan.Net n) throws Exception {
        DatagramSocket s = new DatagramSocket(0);
        try {
            n.network.bindSocket(s);
        } catch (Exception ignored) { }
        s.setSoTimeout(400);
        return s;
    }

    private static int mdns(Lan.Net n, Map<String, Device> devices) {
        int replies = 0;
        DatagramSocket s = null;
        try {
            s = socket(n);
            byte[] q = Mdns.query(Mdns.TYPES);
            InetAddress group = InetAddress.getByName("224.0.0.251");
            for (int i = 0; i < 2; i++) s.send(new DatagramPacket(q, q.length, group, 5353));
            Map<String, String> hostIp = new LinkedHashMap<String, String>();
            Map<String, String> instHost = new LinkedHashMap<String, String>();
            Map<String, Map<String, String>> instTxt = new LinkedHashMap<String, Map<String, String>>();
            Map<String, String> fromIp = new LinkedHashMap<String, String>();
            long end = System.currentTimeMillis() + 3500;
            byte[] buf = new byte[9000];
            while (System.currentTimeMillis() < end) {
                DatagramPacket pk = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(pk);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String src = pk.getAddress().getHostAddress();
                if (!Lan.isPrivate(src) || !Lan.sameBlock(n, src)) continue;
                replies++;
                for (Mdns.Rec r : Mdns.parse(pk.getData(), pk.getLength())) {
                    if (r.type == 1 && r.ipv4 != null) hostIp.put(r.name, r.ipv4);
                    if (r.type == 33 && r.target != null) instHost.put(r.name, r.target);
                    if (r.type == 16 && !r.txt.isEmpty()) instTxt.put(r.name, r.txt);
                    if (r.type == 12 && r.target != null && !r.name.startsWith("_services")) fromIp.put(r.target, src);
                    if (r.type == 33 || r.type == 16) fromIp.put(r.name, src);
                }
            }
            for (Map.Entry<String, String> e : fromIp.entrySet()) {
                String inst = e.getKey();
                String host = instHost.get(inst);
                String ip = host != null && hostIp.containsKey(host) ? hostIp.get(host) : e.getValue();
                if (!Lan.sameBlock(n, ip)) continue;
                Device d = dev(devices, ip);
                String svc = Mdns.serviceOf(inst);
                if (svc != null && svc.startsWith("_")) d.services.add(svc);
                String label = Mdns.instanceLabel(inst);
                if (label != null && !label.startsWith("_") && d.friendly == null && !label.matches("[0-9A-Fa-f:@-]{10,}.*")) d.friendly = label;
                if (host != null && d.hostname == null) d.hostname = host.replace(".local", "");
                Map<String, String> txt = instTxt.get(inst);
                if (txt != null) {
                    if (txt.containsKey("fn") && d.friendly == null) d.friendly = txt.get("fn");
                    if (txt.containsKey("md")) d.model = txt.get("md");
                    if (txt.containsKey("ty")) d.model = txt.get("ty");
                    if (txt.containsKey("model") && d.model == null) d.model = txt.get("model");
                    if (txt.containsKey("usb_mfg")) d.maker = txt.get("usb_mfg");
                    if (txt.containsKey("manufacturer")) d.maker = txt.get("manufacturer");
                }
            }
        } catch (Exception ignored) {
            // No announcements this time; the sweep still runs.
        } finally {
            if (s != null) s.close();
        }
        return replies;
    }

    /** Sends the standard "who's there?" smart-device search and returns {ip, LOCATION, SERVER, ST} for each reply. */
    private static List<String[]> ssdp(Lan.Net n, Map<String, Device> devices) {
        List<String[]> out = new ArrayList<String[]>();
        DatagramSocket s = null;
        try {
            s = socket(n);
            byte[] q = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n").getBytes("US-ASCII");
            InetAddress group = InetAddress.getByName("239.255.255.250");
            for (int i = 0; i < 2; i++) s.send(new DatagramPacket(q, q.length, group, 1900));
            long end = System.currentTimeMillis() + 3500;
            byte[] buf = new byte[4096];
            Set<String> seen = new LinkedHashSet<String>();
            while (System.currentTimeMillis() < end) {
                DatagramPacket pk = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(pk);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String ip = pk.getAddress().getHostAddress();
                if (!Lan.isPrivate(ip) || !Lan.sameBlock(n, ip)) continue;
                String txt = new String(pk.getData(), 0, pk.getLength(), "UTF-8");
                String loc = header(txt, "LOCATION");
                String server = header(txt, "SERVER");
                String st = header(txt, "ST");
                Device d = dev(devices, ip);
                d.services.add("_ssdp");
                if (st != null && st.contains("InternetGatewayDevice")) d.upnpGateway = true;
                if (server != null) d.notes.add("Says it runs: " + clip(server, 80));
                if (loc != null && seen.add(loc)) out.add(new String[]{ip, loc, server, st});
            }
        } catch (Exception ignored) {
        } finally {
            if (s != null) s.close();
        }
        return out;
    }

    private static final Pattern TAG = Pattern.compile("<(friendlyName|manufacturer|modelName|modelNumber|deviceType)>([^<]{1,120})</");

    /** Reads the short description file each smart device points to. Only same-network addresses, 2 seconds each. */
    private static void describe(Lan.Net n, List<String[]> found, Map<String, Device> devices) {
        int count = 0;
        for (String[] f : found) {
            if (count++ >= 20) break;
            HttpURLConnection h = null;
            try {
                URL u = new URL(f[1]);
                String host = u.getHost();
                if (!Lan.isPrivate(host) || !Lan.sameBlock(n, host) || !"http".equals(u.getProtocol())) continue;
                h = (HttpURLConnection) n.network.openConnection(u);
                h.setConnectTimeout(2000);
                h.setReadTimeout(2000);
                h.setInstanceFollowRedirects(false);
                InputStream in = h.getInputStream();
                byte[] buf = new byte[65536];
                int total = 0, r;
                while (total < buf.length && (r = in.read(buf, total, buf.length - total)) > 0) total += r;
                String xml = new String(buf, 0, total, "UTF-8");
                Device d = dev(devices, host);
                Matcher m = TAG.matcher(xml);
                while (m.find()) {
                    String k = m.group(1), v = m.group(2).trim();
                    if (k.equals("friendlyName") && d.friendly == null) d.friendly = v;
                    else if (k.equals("manufacturer") && d.maker == null) d.maker = v;
                    else if (k.equals("modelName") && d.model == null) d.model = v;
                    else if (k.equals("deviceType") && v.contains("InternetGatewayDevice")) d.upnpGateway = true;
                }
            } catch (Exception ignored) {
            } finally {
                if (h != null) h.disconnect();
            }
        }
    }

    /** Asks every address in the phone's block to say hello (ping), and looks up names the router knows. */
    private static void sweep(final Lan.Net n, final Map<String, Device> devices) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(48);
        for (final String ip : n.sweepTargets()) {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        InetAddress a = InetAddress.getByName(ip);
                        boolean known;
                        synchronized (devices) {
                            known = devices.containsKey(ip);
                        }
                        boolean ping = a.isReachable(900);
                        if (ping || known) {
                            Device d = dev(devices, ip);
                            if (ping) d.answeredPing = true;
                            String name = a.getCanonicalHostName();
                            if (name != null && !name.equals(ip) && d.hostname == null) {
                                d.hostname = name.replaceAll("\\.(lan|home|local|localdomain|home\\.arpa)$", "");
                            }
                        }
                    } catch (Exception ignored) { }
                }
            });
        }
        pool.shutdown();
        if (!pool.awaitTermination(40, TimeUnit.SECONDS)) pool.shutdownNow();
    }

    private static final String[][] MAKERS = {
        {"iphone|ipad|macbook|imac|apple|airport", "Apple"}, {"galaxy|samsung|smartthings", "Samsung"},
        {"pixel|chromecast|google|nest", "Google"}, {"echo|amazon|fire-?tv|kindle|ring", "Amazon"}, {"roku", "Roku"},
        {"officejet|laserjet|deskjet|envy|hp[-_ ]", "HP"}, {"epson", "Epson"}, {"canon", "Canon"}, {"brother", "Brother"},
        {"sonos", "Sonos"}, {"tplink|tp-link|deco|kasa|tapo", "TP-Link"}, {"netgear|orbi", "Netgear"}, {"linksys|velop", "Linksys"},
        {"asus|rt-ax|rt-ac", "ASUS"}, {"eero", "eero"}, {"xiaomi|mi-|redmi", "Xiaomi"}, {"wyze", "Wyze"}, {"eufy", "Eufy"},
        {"philips|hue", "Philips Hue"}, {"ecobee", "ecobee"}, {"tesla", "Tesla"}, {"nintendo", "Nintendo"},
        {"playstation|ps4|ps5", "Sony PlayStation"}, {"xbox", "Microsoft Xbox"}, {"desktop-|laptop-|windows", "Windows PC"},
        {"android", "Android device"}, {"raspberrypi", "Raspberry Pi"}, {"espressif|esp_|esp32|esp8266", "Small smart-home chip (Espressif)"},
        {"lg|webos", "LG"}, {"vizio", "Vizio"}, {"tcl", "TCL"}, {"synology", "Synology"}, {"qnap", "QNAP"},
    };

    static void guessMaker(Device d) {
        if (d.maker != null) return;
        String hay = ((d.friendly == null ? "" : d.friendly) + " " + (d.model == null ? "" : d.model) + " "
            + (d.hostname == null ? "" : d.hostname) + " " + d.notes).toLowerCase(Locale.US);
        for (String[] m : MAKERS) {
            if (Pattern.compile("(^|[^a-z])(" + m[0] + ")").matcher(hay).find()) {
                d.maker = m[1];
                return;
            }
        }
    }

    static String header(String msg, String name) {
        for (String line : msg.split("\r?\n")) {
            int c = line.indexOf(':');
            if (c > 0 && line.substring(0, c).trim().equalsIgnoreCase(name)) return line.substring(c + 1).trim();
        }
        return null;
    }

    static String clip(String s, int n) {
        s = s.replaceAll("[\\p{Cntrl}]", " ").trim();
        return s.length() > n ? s.substring(0, n) + "..." : s;
    }

    /** Knocks once on a port: connects, reads a greeting if the device sends one first, then hangs up. */
    static String knock(Lan.Net n, String ip, int port, boolean readGreeting) {
        java.net.Socket s = new java.net.Socket();
        try {
            try {
                n.network.bindSocket(s);
            } catch (Exception ignored) { }
            s.connect(new InetSocketAddress(ip, port), 500);
            if (!readGreeting) return "open";
            s.setSoTimeout(800);
            byte[] b = new byte[96];
            int r = s.getInputStream().read(b);
            return r > 0 ? clip(new String(b, 0, r, "US-ASCII"), 80) : "open";
        } catch (SocketTimeoutException e) {
            return s.isConnected() ? "open" : null;
        } catch (Exception e) {
            return null;
        } finally {
            try { s.close(); } catch (Exception ignored) { }
        }
    }
}
