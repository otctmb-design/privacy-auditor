package com.tct.auditor.scan;

import android.content.Context;

import com.tct.auditor.data.Db;

import java.util.List;

/**
 * Capability 2: the seen-again engine. Remembers when each tracker was heard (time, signal strength and which
 * listen it was), never where. A tracker heard in several separate listens spread over time is worth checking,
 * because a stranger's tracker usually passes by once.
 */
public final class SeenAgain {
    private SeenAgain() {}

    /** Minimum gap between listens for them to count as separate moments. */
    static final long APART = 5 * 60 * 1000L;
    /** Separate moments needed before the app calls it "seen again". */
    static final int MOMENTS = 3;
    /** Time from first to last sighting needed for "seen again". */
    static final long SPAN = 20 * 60 * 1000L;

    /** Saves the trackers from one listen. Other gadgets aren't saved. */
    public static void record(Context c, List<Ble.Seen> seen, long session) {
        Db db = Db.get(c);
        for (Ble.Seen s : seen) {
            if (!s.kind.tracker) continue;
            db.addSighting(s.fingerprint(), s.kind.name(), session, s.bestRssi, session);
            if (s.kind.away) db.addSighting(kindKey(s.kind), s.kind.name(), session, s.bestRssi, session);
        }
    }

    /** One record per listen for "some tracker of this kind, away from its owner, was here". */
    public static String kindKey(Ble.Kind k) {
        return "ANY:" + k.name();
    }

    /** What the history says about one gadget. */
    public static final class Story {
        public int moments;
        public long first;
        public long last;
        public int[] rssi = new int[0];
        public long[] times = new long[0];

        public boolean seenAgain() {
            return moments >= MOMENTS && last - first >= SPAN;
        }

        /** Signal trend across the last few moments. */
        public String trend() {
            if (rssi.length < 3) return "not enough readings yet";
            int n = rssi.length;
            int recent = (rssi[n - 1] + rssi[n - 2]) / 2;
            int earlier = (rssi[0] + rssi[1]) / 2;
            if (recent - earlier >= 8) return "getting closer";
            if (earlier - recent >= 8) return "getting further away";
            return "staying about the same distance";
        }

        /** Tiny bar chart of signal strength, one bar per moment, for the timeline. */
        public String bars() {
            String levels = "\u2581\u2582\u2583\u2584\u2585\u2586\u2587\u2588";
            StringBuilder sb = new StringBuilder();
            int from = Math.max(0, rssi.length - 24);
            for (int i = from; i < rssi.length; i++) {
                int v = Math.max(-100, Math.min(-40, rssi[i]));
                int idx = (v + 100) * 7 / 60;
                sb.append(levels.charAt(idx));
            }
            return sb.toString();
        }
    }

    public static Story story(Context c, String fp, long since) {
        List<long[]> rows = Db.get(c).sightings(fp, since);
        Story st = new Story();
        st.rssi = new int[rows.size()];
        st.times = new long[rows.size()];
        long lastMoment = -1;
        for (int i = 0; i < rows.size(); i++) {
            long[] r = rows.get(i);
            st.times[i] = r[0];
            st.rssi[i] = (int) r[1];
            if (i == 0) st.first = r[0];
            st.last = r[0];
            if (lastMoment < 0 || r[0] - lastMoment >= APART) {
                st.moments++;
                lastMoment = r[0];
            }
        }
        return st;
    }
}
