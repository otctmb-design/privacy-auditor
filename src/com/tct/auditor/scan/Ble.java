package com.tct.auditor.scan;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.ParcelUuid;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Tracker Radar's radio helpers (capabilities 1, 4, 8). Listens only: it never connects, pairs or sends.
 * Gadget types are recognised from the public pattern of their broadcast, not from their radio address,
 * because trackers change that address on purpose.
 */
public final class Ble {
    private Ble() {}

    /** What kind of signal this is. "separated" kinds are trackers that say they are away from their owner. */
    public enum Kind {
        FINDMY_AWAY("Find My tracker away from its owner", "AirTag or another Apple Find My tracker", true, true),
        FINDMY_NEAR("Find My tracker near its owner", "AirTag or another Apple Find My tracker", true, false),
        GOOGLE_AWAY("Find Hub tracker away from its owner", "Tracker on Google's Find Hub network (Chipolo, Pebblebee, Eufy and others)", true, true),
        GOOGLE_NEAR("Find Hub tracker", "Tracker on Google's Find Hub network", true, false),
        SMARTTAG("Samsung SmartTag", "Samsung SmartTag", true, false),
        TILE("Tile tracker", "Tile tracker", true, false),
        CHIPOLO("Chipolo tracker", "Chipolo tracker", true, false),
        DULT("Tracker using the anti-stalking standard", "Tracker that follows the shared anti-stalking standard (DULT)", true, false),
        IBEACON("iBeacon", "Shop or location beacon (iBeacon)", false, false),
        EDDYSTONE("Eddystone beacon", "Shop or location beacon (Eddystone)", false, false),
        APPLE("Apple device", "iPhone, AirPods, Watch or other Apple device", false, false),
        MICROSOFT("Windows device", "Windows laptop or PC", false, false),
        OTHER("Other Bluetooth gadget", "Headphones, watch, speaker, car or other gadget", false, false);

        public final String label;
        public final String plain;
        public final boolean tracker;
        public final boolean away;

        Kind(String label, String plain, boolean tracker, boolean away) {
            this.label = label;
            this.plain = plain;
            this.tracker = tracker;
            this.away = away;
        }
    }

    /** One gadget heard during a listen. */
    public static final class Seen {
        public final String address;
        public final Kind kind;
        public final String name;
        public final byte[] raw;
        public int bestRssi;
        public int lastRssi;
        public int heard;

        Seen(String address, Kind kind, String name, byte[] raw, int rssi) {
            this.address = address;
            this.kind = kind;
            this.name = name;
            this.raw = raw;
            this.bestRssi = rssi;
            this.lastRssi = rssi;
            this.heard = 1;
        }

        /** Stable for as long as the gadget keeps its current radio address. Hashed so the raw address isn't stored. */
        public String fingerprint() {
            return kind.name() + ":" + shortHash(address);
        }
    }

    // ---- Recognising a broadcast (pure, no radio needed) ----

    static final int APPLE_ID = 0x004C;
    static final int MICROSOFT_ID = 0x0006;
    static final int UUID_SMARTTAG = 0xFD5A;
    static final int UUID_TILE_1 = 0xFEED;
    static final int UUID_TILE_2 = 0xFEEC;
    static final int UUID_CHIPOLO = 0xFE33;
    static final int UUID_EDDYSTONE = 0xFEAA;
    static final int UUID_DULT = 0xFCB2;

    /** Sorts a raw broadcast into a kind. */
    public static Kind classify(byte[] raw, String name) {
        Map<Integer, byte[]> maker = new LinkedHashMap<Integer, byte[]>();
        Map<Integer, byte[]> service = new LinkedHashMap<Integer, byte[]>();
        List<Integer> uuids = new ArrayList<Integer>();
        parse(raw, maker, service, uuids);

        byte[] fe = service.get(UUID_EDDYSTONE);
        if (fe != null && fe.length > 0) {
            int frame = fe[0] & 0xFF;
            if (frame == 0x41) return Kind.GOOGLE_AWAY;
            if (frame == 0x40) return Kind.GOOGLE_NEAR;
            return Kind.EDDYSTONE;
        }
        if (service.containsKey(UUID_DULT) || uuids.contains(UUID_DULT)) return Kind.DULT;
        if (service.containsKey(UUID_SMARTTAG) || uuids.contains(UUID_SMARTTAG)) return Kind.SMARTTAG;
        if (service.containsKey(UUID_TILE_1) || service.containsKey(UUID_TILE_2)
            || uuids.contains(UUID_TILE_1) || uuids.contains(UUID_TILE_2)) return Kind.TILE;
        if (service.containsKey(UUID_CHIPOLO) || uuids.contains(UUID_CHIPOLO)) return Kind.CHIPOLO;

        byte[] apple = maker.get(APPLE_ID);
        if (apple != null && apple.length >= 2) {
            int type = apple[0] & 0xFF;
            int len = apple[1] & 0xFF;
            if (type == 0x12) return len >= 0x19 ? Kind.FINDMY_AWAY : Kind.FINDMY_NEAR;
            if (type == 0x02 && len == 0x15) return Kind.IBEACON;
            return Kind.APPLE;
        }
        if (maker.containsKey(MICROSOFT_ID)) return Kind.MICROSOFT;
        if (name != null) {
            String n = name.toLowerCase();
            if (n.contains("tile")) return Kind.TILE;
            if (n.contains("smarttag")) return Kind.SMARTTAG;
            if (n.contains("chipolo")) return Kind.CHIPOLO;
        }
        return Kind.OTHER;
    }

    /** Reads the standard Bluetooth broadcast structure: maker data, 16-bit service data and 16-bit service ids. */
    static void parse(byte[] raw, Map<Integer, byte[]> maker, Map<Integer, byte[]> service, List<Integer> uuids) {
        if (raw == null) return;
        int i = 0;
        while (i < raw.length) {
            int len = raw[i] & 0xFF;
            if (len == 0) break;
            if (i + 1 + len > raw.length) break;
            int type = raw[i + 1] & 0xFF;
            int start = i + 2;
            int n = len - 1;
            if (type == 0xFF && n >= 2) {
                int id = (raw[start] & 0xFF) | ((raw[start + 1] & 0xFF) << 8);
                maker.put(id, slice(raw, start + 2, n - 2));
            } else if (type == 0x16 && n >= 2) {
                int id = (raw[start] & 0xFF) | ((raw[start + 1] & 0xFF) << 8);
                service.put(id, slice(raw, start + 2, n - 2));
            } else if ((type == 0x02 || type == 0x03) && n >= 2) {
                for (int k = 0; k + 1 < n; k += 2) uuids.add((raw[start + k] & 0xFF) | ((raw[start + k + 1] & 0xFF) << 8));
            }
            i += len + 1;
        }
    }

    private static byte[] slice(byte[] a, int from, int n) {
        byte[] out = new byte[Math.max(0, n)];
        System.arraycopy(a, from, out, 0, out.length);
        return out;
    }

    /** Hex of the meaningful part of a broadcast, for the raw signal viewer (capability 4). */
    public static String hex(byte[] raw) {
        if (raw == null) return "";
        int end = raw.length;
        while (end > 0 && raw[end - 1] == 0) end--;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < end; i++) {
            if (i > 0) sb.append(i % 8 == 0 ? "\n" : " ");
            sb.append(String.format("%02X", raw[i] & 0xFF));
        }
        return sb.toString();
    }

    /** A rough distance in words. Signal strength is a Sensor estimate, never a measurement. */
    public static String distance(int rssi) {
        if (rssi >= -55) return "very close (about an arm's length)";
        if (rssi >= -70) return "close (a few steps)";
        if (rssi >= -85) return "nearby (same room or the next one)";
        return "far (at the edge of range)";
    }

    static String shortHash(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(("radar|" + s).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(String.format("%02x", d[i] & 0xFF));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    // ---- Permissions and listening ----

    static boolean granted(Context c, String p) {
        return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    /** Permissions Android needs before it lets an app listen for Bluetooth gadgets. */
    public static String[] scanPermissions() {
        if (Build.VERSION.SDK_INT >= 31) return new String[]{Manifest.permission.BLUETOOTH_SCAN};
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    public static boolean canScan(Context c) {
        if (Build.VERSION.SDK_INT >= 31) return granted(c, Manifest.permission.BLUETOOTH_SCAN);
        return granted(c, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    public static BluetoothAdapter adapter(Context c) {
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    public static boolean hasBle(Context c) {
        return c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE);
    }

    /** Thrown when Android refuses to start a listen (often: too many listens in 30 seconds). */
    public static final class ScanRefused extends Exception {
        public final int code;

        ScanRefused(int code) {
            super(code == 6 || code == 2
                ? "Android paused Bluetooth listening because it was started too often. Wait 30 seconds and try again."
                : "Android wouldn't start a Bluetooth listen (code " + code + ").");
            this.code = code;
        }
    }

    /**
     * Listens for the given time. With trackersOnly, only tracker-shaped broadcasts are asked for, which also
     * lets Android keep listening while the screen is off (follow-me mode).
     */
    public static List<Seen> listen(Context c, long millis, boolean trackersOnly) throws ScanRefused, InterruptedException {
        BluetoothAdapter a = adapter(c);
        if (a == null || !a.isEnabled()) return new ArrayList<Seen>();
        BluetoothLeScanner scanner = a.getBluetoothLeScanner();
        if (scanner == null) return new ArrayList<Seen>();

        final Map<String, Seen> found = new LinkedHashMap<String, Seen>();
        final int[] error = {0};
        final CountDownLatch failed = new CountDownLatch(1);
        ScanCallback cb = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult r) {
                add(r);
            }

            @Override
            public void onBatchScanResults(List<ScanResult> results) {
                for (ScanResult r : results) add(r);
            }

            @Override
            public void onScanFailed(int errorCode) {
                error[0] = errorCode;
                failed.countDown();
            }

            private void add(ScanResult r) {
                if (r == null || r.getDevice() == null) return;
                byte[] raw = r.getScanRecord() == null ? null : r.getScanRecord().getBytes();
                String name = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
                String addr = r.getDevice().getAddress();
                synchronized (found) {
                    Seen s = found.get(addr);
                    if (s == null) {
                        found.put(addr, new Seen(addr, classify(raw, name), name, raw, r.getRssi()));
                    } else {
                        s.heard++;
                        s.lastRssi = r.getRssi();
                        if (r.getRssi() > s.bestRssi) s.bestRssi = r.getRssi();
                    }
                }
            }
        };
        ScanSettings settings = new ScanSettings.Builder()
            .setScanMode(trackersOnly ? ScanSettings.SCAN_MODE_LOW_POWER : ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        try {
            if (trackersOnly) scanner.startScan(trackerFilters(), settings, cb);
            else scanner.startScan(null, settings, cb);
            if (failed.await(millis, TimeUnit.MILLISECONDS)) throw new ScanRefused(error[0]);
        } catch (SecurityException e) {
            throw new ScanRefused(-1);
        } finally {
            try { scanner.stopScan(cb); } catch (Exception ignored) { }
        }
        synchronized (found) {
            return new ArrayList<Seen>(found.values());
        }
    }

    private static ParcelUuid uuid16(int u) {
        return new ParcelUuid(UUID.fromString(String.format("0000%04x-0000-1000-8000-00805f9b34fb", u)));
    }

    static List<ScanFilter> trackerFilters() {
        List<ScanFilter> f = new ArrayList<ScanFilter>();
        f.add(new ScanFilter.Builder().setManufacturerData(APPLE_ID, new byte[]{0x12}, new byte[]{(byte) 0xFF}).build());
        int[] ids = {UUID_EDDYSTONE, UUID_DULT, UUID_SMARTTAG, UUID_TILE_1, UUID_TILE_2, UUID_CHIPOLO};
        for (int id : ids) f.add(new ScanFilter.Builder().setServiceData(uuid16(id), new byte[0]).build());
        return f;
    }

    /** Names of common services a gadget can list (capability 5). */
    public static String serviceName(UUID u) {
        String s = u.toString().toLowerCase();
        if (!s.endsWith("-0000-1000-8000-00805f9b34fb")) return "Maker's own service";
        int id = Integer.parseInt(s.substring(4, 8), 16);
        switch (id) {
            case 0x1800: return "Basic info (name and appearance)";
            case 0x1801: return "Connection housekeeping";
            case 0x180A: return "Maker and model info";
            case 0x180F: return "Battery level";
            case 0x1802: return "Make a sound (Immediate Alert)";
            case 0x1803: return "Out-of-range alert";
            case 0x1804: return "Signal power";
            case 0x180D: return "Heart rate";
            case 0x1812: return "Keyboard, mouse or remote (HID)";
            case 0x110B: return "Audio";
            case 0xFD44: return "Apple Find My accessory";
            case 0xFEAA: return "Google beacon (Eddystone)";
            case 0xFD5A: return "Samsung SmartTag";
            case 0xFEED: case 0xFEEC: return "Tile";
            case 0xFE33: return "Chipolo";
            case 0xFCB2: return "Anti-stalking standard (DULT)";
            case 0xFE2C: return "Google Fast Pair";
            default: return String.format("Standard service 0x%04X", id);
        }
    }
}
