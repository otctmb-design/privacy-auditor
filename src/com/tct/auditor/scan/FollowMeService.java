package com.tct.auditor.scan;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Capability 3: follow-me mode. A visible, stoppable background helper that listens for trackers for 8 seconds
 * every minute and warns you if a tracker that is away from its owner keeps showing up. No GPS, nothing sent
 * anywhere. Stops by itself after 8 hours.
 */
public final class FollowMeService extends Service {
    public static final String ACTION_STOP = "com.tct.auditor.FOLLOW_ME_STOP";
    static final String CH_RUN = "followme";
    static final String CH_ALERT = "followme_alert";
    static final int ID_RUN = 41;
    static final long EVERY_MS = 60000;
    static final long LISTEN_MS = 8000;
    static final long MAX_RUN_MS = 8L * 3600 * 1000;

    /** One tracker heard during this run, for the live timeline. */
    public static final class Track {
        public final String fp;
        public final Ble.Kind kind;
        public final List<long[]> points = new ArrayList<long[]>();
        public boolean alerted;

        Track(String fp, Ble.Kind kind) {
            this.fp = fp;
            this.kind = kind;
        }
    }

    private static final Object LOCK = new Object();
    private static boolean running;
    private static long startedAt;
    private static int listens;
    private static String lastProblem;
    private static final Map<String, Track> TRACKS = new LinkedHashMap<String, Track>();

    public static boolean isRunning() {
        synchronized (LOCK) { return running; }
    }

    public static long startedAt() {
        synchronized (LOCK) { return startedAt; }
    }

    public static int listens() {
        synchronized (LOCK) { return listens; }
    }

    public static String lastProblem() {
        synchronized (LOCK) { return lastProblem; }
    }

    /** A copy of the timeline, safe to read on the main thread. */
    public static List<Track> tracks() {
        synchronized (LOCK) {
            List<Track> out = new ArrayList<Track>();
            for (Track t : TRACKS.values()) {
                Track c = new Track(t.fp, t.kind);
                c.points.addAll(t.points);
                c.alerted = t.alerted;
                out.add(c);
            }
            return out;
        }
    }

    public static void start(Context c) {
        Intent i = new Intent(c, FollowMeService.class);
        c.startForegroundService(i);
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, FollowMeService.class));
    }

    private HandlerThread thread;
    private Handler handler;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        channels();
        Notification n = runningNote("Listening for trackers every minute.");
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(ID_RUN, n);
        } catch (Exception e) {
            synchronized (LOCK) { lastProblem = "Android didn't allow follow-me mode to start: " + e.getMessage(); }
            stopSelf();
            return START_NOT_STICKY;
        }
        synchronized (LOCK) {
            if (running) return START_NOT_STICKY;
            running = true;
            startedAt = System.currentTimeMillis();
            listens = 0;
            lastProblem = null;
            TRACKS.clear();
        }
        thread = new HandlerThread("followme");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(tick);
        return START_NOT_STICKY;
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            if (now - startedAt() > MAX_RUN_MS) {
                stopSelf();
                return;
            }
            if (BleRadarCheck.radioGate(FollowMeService.this).ready()) {
                try {
                    List<Ble.Seen> seen = Ble.listen(FollowMeService.this, LISTEN_MS, true);
                    SeenAgain.record(FollowMeService.this, seen, now);
                    update(seen, now);
                    synchronized (LOCK) { lastProblem = null; }
                } catch (Ble.ScanRefused e) {
                    synchronized (LOCK) { lastProblem = e.getMessage(); }
                } catch (InterruptedException e) {
                    return;
                } catch (Exception e) {
                    synchronized (LOCK) { lastProblem = "A listen failed: " + e.getMessage(); }
                }
            } else {
                synchronized (LOCK) { lastProblem = "Bluetooth is off or permission was removed, so it's paused."; }
            }
            synchronized (LOCK) { listens++; }
            refreshNote();
            if (handler != null) handler.postDelayed(this, EVERY_MS);
        }
    };

    private void update(List<Ble.Seen> seen, long now) {
        List<Track> alert = new ArrayList<Track>();
        synchronized (LOCK) {
            for (Ble.Seen s : seen) {
                if (!s.kind.tracker) continue;
                String fp = s.fingerprint();
                Track t = TRACKS.get(fp);
                if (t == null) TRACKS.put(fp, t = new Track(fp, s.kind));
                t.points.add(new long[]{now, s.bestRssi});
            }
        }
        for (Ble.Seen s : seen) {
            if (!s.kind.away) continue;
            SeenAgain.Story st = SeenAgain.story(this, s.fingerprint(), startedAt());
            if (!st.seenAgain()) continue;
            synchronized (LOCK) {
                Track t = TRACKS.get(s.fingerprint());
                if (t != null && !t.alerted) {
                    t.alerted = true;
                    alert.add(t);
                }
            }
        }
        for (Track t : alert) warn(t);
    }

    private void channels() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH_RUN, "Follow-me mode running", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CH_ALERT, "Tracker warnings", NotificationManager.IMPORTANCE_HIGH));
    }

    private PendingIntent openRadar() {
        Intent i = new Intent();
        i.setClassName(this, "com.tct.auditor.ui.RadarActivity");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 1, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification runningNote(String text) {
        Intent stop = new Intent(this, FollowMeService.class).setAction(ACTION_STOP);
        PendingIntent ps = PendingIntent.getService(this, 2, stop, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CH_RUN)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Follow-me mode is on")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openRadar())
            .addAction(new Notification.Action.Builder(null, "Stop", ps).build())
            .build();
    }

    private void refreshNote() {
        int n;
        String problem;
        synchronized (LOCK) {
            n = TRACKS.size();
            problem = lastProblem;
        }
        String text = problem != null ? problem
            : n == 0 ? "No trackers heard so far. Listening every minute."
            : n + (n == 1 ? " tracker" : " trackers") + " heard so far. Tap to see the timeline.";
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        try {
            nm.notify(ID_RUN, runningNote(text));
        } catch (SecurityException ignored) { }
    }

    private void warn(Track t) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        Notification n = new Notification.Builder(this, CH_ALERT)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("A tracker keeps showing up near you")
            .setContentText(t.kind.label + ". Tap to see when it was heard.")
            .setStyle(new Notification.BigTextStyle().bigText(t.kind.label + " has been near you at several times. "
                + "Check your bag, pockets and car. If you feel unsafe, contact the police."))
            .setAutoCancel(true)
            .setContentIntent(openRadar())
            .build();
        try {
            nm.notify(100 + (t.fp.hashCode() & 0xFFFF), n);
        } catch (SecurityException ignored) { }
    }

    @Override
    public void onDestroy() {
        synchronized (LOCK) { running = false; }
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        handler = null;
        super.onDestroy();
    }
}
