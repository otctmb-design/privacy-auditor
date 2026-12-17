package com.tct.auditor.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tct.auditor.core.Gate;
import com.tct.auditor.scan.Ble;
import com.tct.auditor.scan.BleRadarCheck;
import com.tct.auditor.scan.FollowMeService;
import com.tct.auditor.scan.GattPeek;
import com.tct.auditor.scan.SeenAgain;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Tracker Radar's live screen: listen now, follow-me mode with its timeline, raw signals and service list. */
public class RadarActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView followStatus;
    private Button followButton;
    private LinearLayout timeline;
    private LinearLayout liveList;
    private Button listenButton;
    private boolean visible;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = Ui.screen(this);
        col.addView(Ui.h1(this, "Live radar"));
        col.addView(Ui.sub(this, "Everything here stays on your phone. No GPS is used. Signal strength is a rough "
            + "guess at distance (Sensor estimate), and tracker types are Pattern matches."));

        LinearLayout follow = Ui.card(this);
        follow.addView(Ui.text(this, "Follow-me mode", 16, Ui.TEXT, true));
        follow.addView(Ui.sub(this, "Listens for trackers for 8 seconds every minute, even with the screen off, and "
            + "warns you if a tracker away from its owner keeps showing up over 20 minutes or more. A notification "
            + "shows while it's on, with a Stop button. It stops by itself after 8 hours. Uses a little extra battery."));
        if (Build.VERSION.SDK_INT == 29 || Build.VERSION.SDK_INT == 30) {
            follow.addView(Ui.sub(this, "On this Android version, Android may only pass on Bluetooth signals while this "
                + "app is open, so keep it on screen for best results."));
        }
        followStatus = Ui.body(this, "");
        follow.addView(followStatus);
        followButton = Ui.button(this, "", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFollow();
            }
        });
        follow.addView(followButton);
        col.addView(follow);

        LinearLayout tl = Ui.card(this);
        tl.addView(Ui.text(this, "Tracker timeline", 16, Ui.TEXT, true));
        tl.addView(Ui.sub(this, "Trackers heard while follow-me mode was on. Bars show signal strength each minute "
            + "(taller is closer)."));
        timeline = new LinearLayout(this);
        timeline.setOrientation(LinearLayout.VERTICAL);
        tl.addView(timeline);
        col.addView(tl);

        LinearLayout live = Ui.card(this);
        live.addView(Ui.text(this, "Listen now", 16, Ui.TEXT, true));
        live.addView(Ui.sub(this, "Lists every Bluetooth gadget heard in 10 seconds, closest first. Tap one to see its "
            + "raw signal, or to ask it which services it offers."));
        listenButton = Ui.button(this, "Listen for 10 seconds", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listenNow();
            }
        });
        live.addView(listenButton);
        liveList = new LinearLayout(this);
        liveList.setOrientation(LinearLayout.VERTICAL);
        live.addView(liveList);
        col.addView(live);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        refresh.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        main.removeCallbacks(refresh);
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            boolean on = FollowMeService.isRunning();
            followButton.setText(on ? "Stop follow-me mode" : "Start follow-me mode");
            String s;
            if (on) {
                s = "On since " + clock(FollowMeService.startedAt()) + ". Listens so far: " + FollowMeService.listens() + ".";
            } else {
                s = "Off.";
            }
            String problem = FollowMeService.lastProblem();
            if (problem != null) s += "\n" + problem;
            followStatus.setText(s);
            drawTimeline();
            if (visible) main.postDelayed(this, 3000);
        }
    };

    private void toggleFollow() {
        if (FollowMeService.isRunning()) {
            FollowMeService.stop(this);
            main.postDelayed(refresh, 300);
            return;
        }
        Gate g = BleRadarCheck.radioGate(this);
        if (g.kind == Gate.Kind.NEEDS_PERMISSION) {
            Toast.makeText(this, g.why, Toast.LENGTH_LONG).show();
            Perms.request(this, g.permissions);
            return;
        }
        if (!g.ready()) {
            Toast.makeText(this, g.why, Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && !Perms.has(this, Manifest.permission.POST_NOTIFICATIONS)) {
            Perms.request(this, new String[]{Manifest.permission.POST_NOTIFICATIONS});
            Toast.makeText(this, "Allow notifications so the app can warn you. Then tap Start again.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            FollowMeService.start(this);
        } catch (Exception e) {
            Toast.makeText(this, "Android didn't allow follow-me mode to start.", Toast.LENGTH_LONG).show();
        }
        main.postDelayed(refresh, 500);
    }

    private void drawTimeline() {
        timeline.removeAllViews();
        List<FollowMeService.Track> tracks = FollowMeService.tracks();
        if (tracks.isEmpty()) {
            timeline.addView(Ui.body(this, FollowMeService.isRunning() ? "No trackers heard yet." : "Nothing yet. Start follow-me mode."));
            return;
        }
        for (FollowMeService.Track t : tracks) {
            SeenAgain.Story st = SeenAgain.story(this, t.fp, FollowMeService.startedAt());
            String head = (t.alerted ? "\u26A0 " : "") + t.kind.label;
            timeline.addView(Ui.text(this, head, 15, Ui.TEXT, true));
            int last = (int) t.points.get(t.points.size() - 1)[1];
            timeline.addView(Ui.sub(this, "First " + clock(t.points.get(0)[0]) + ", last " + clock(t.points.get(t.points.size() - 1)[0])
                + ". Heard in " + t.points.size() + " listens (" + st.moments + " separate moments). Now "
                + Ble.distance(last) + ", " + st.trend() + "."));
            timeline.addView(Ui.text(this, st.bars(), 18, Ui.ACCENT, false));
        }
    }

    private void listenNow() {
        Gate g = BleRadarCheck.radioGate(this);
        if (g.kind == Gate.Kind.NEEDS_PERMISSION) {
            Toast.makeText(this, g.why, Toast.LENGTH_LONG).show();
            Perms.request(this, g.permissions);
            return;
        }
        if (!g.ready()) {
            Toast.makeText(this, g.why, Toast.LENGTH_LONG).show();
            return;
        }
        listenButton.setEnabled(false);
        listenButton.setText("Listening...");
        liveList.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Ble.Seen> seen = null;
                String problem = null;
                try {
                    seen = Ble.listen(RadarActivity.this, BleRadarCheck.LISTEN_MS, false);
                    SeenAgain.record(RadarActivity.this, seen, System.currentTimeMillis());
                } catch (Ble.ScanRefused e) {
                    problem = e.getMessage();
                } catch (InterruptedException e) {
                    problem = "Stopped.";
                }
                final List<Ble.Seen> result = seen;
                final String why = problem;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        listenButton.setEnabled(true);
                        listenButton.setText("Listen for 10 seconds");
                        if (isFinishing()) return;
                        showList(result, why);
                    }
                });
            }
        }).start();
    }

    private void showList(List<Ble.Seen> seen, String problem) {
        liveList.removeAllViews();
        if (problem != null) {
            liveList.addView(Ui.body(this, problem));
            return;
        }
        if (seen == null || seen.isEmpty()) {
            liveList.addView(Ui.body(this, "Nothing heard."));
            return;
        }
        List<Ble.Seen> sorted = new ArrayList<Ble.Seen>(seen);
        Collections.sort(sorted, new Comparator<Ble.Seen>() {
            @Override
            public int compare(Ble.Seen a, Ble.Seen b) {
                if (a.kind.tracker != b.kind.tracker) return a.kind.tracker ? -1 : 1;
                return b.bestRssi - a.bestRssi;
            }
        });
        liveList.addView(Ui.sub(this, sorted.size() + " heard. Trackers first, then closest first."));
        for (final Ble.Seen s : sorted) {
            String label = (s.kind.tracker ? "\u25CF " : "") + s.kind.label + (s.name != null ? " \u201C" + s.name + "\u201D" : "");
            Button row = Ui.button(this, label + "\n" + Ble.distance(s.bestRssi) + ", " + s.bestRssi + " dBm", false,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        details(s);
                    }
                });
            row.setTextSize(14);
            liveList.addView(row);
        }
    }

    private void details(final Ble.Seen s) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        col.setPadding(p, p, p, 0);
        col.addView(Ui.text(this, s.kind.label, 17, Ui.TEXT, true));
        col.addView(Ui.sub(this, s.kind.plain));
        col.addView(Ui.body(this, "Distance: " + Ble.distance(s.bestRssi) + " (sensor estimate)\nSignal: " + s.bestRssi
            + " dBm, heard " + s.heard + " times\nCode for this gadget: " + s.fingerprint()));
        col.addView(Ui.text(this, "Raw signal (hex)", 14, Ui.TEXT, true));
        TextView hex = Ui.text(this, Ble.hex(s.raw), 13, Ui.SUB, false);
        hex.setTypeface(android.graphics.Typeface.MONOSPACE);
        hex.setTextIsSelectable(true);
        col.addView(hex);
        col.addView(Ui.sub(this, "\"List its services\" connects for a moment and asks what the gadget offers. It reads "
            + "nothing else and changes nothing. Many trackers refuse anyone but their owner."));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(col);
        new AlertDialog.Builder(this).setView(sv).setNegativeButton("Close", null)
            .setPositiveButton("List its services", new android.content.DialogInterface.OnClickListener() {
                @Override
                public void onClick(android.content.DialogInterface d, int w) {
                    peek(s);
                }
            }).show();
    }

    private void peek(final Ble.Seen s) {
        if (Build.VERSION.SDK_INT >= 31 && !Perms.has(this, Manifest.permission.BLUETOOTH_CONNECT)) {
            Toast.makeText(this, "Android needs your OK for \"Nearby devices\" first. Then tap it again.", Toast.LENGTH_LONG).show();
            Perms.request(this, new String[]{Manifest.permission.BLUETOOTH_CONNECT});
            return;
        }
        Toast.makeText(this, "Asking the gadget (up to 15 seconds)...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<String> lines = GattPeek.services(RadarActivity.this, s.address);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        StringBuilder sb = new StringBuilder();
                        for (String l : lines) sb.append("\u2022 ").append(l).append('\n');
                        new AlertDialog.Builder(RadarActivity.this).setTitle(s.kind.label + ": services")
                            .setMessage(sb.toString().trim()).setPositiveButton("OK", null).show();
                    }
                });
            }
        }).start();
    }

    private static String clock(long t) {
        return new SimpleDateFormat("h:mm a", Locale.US).format(new Date(t));
    }
}
