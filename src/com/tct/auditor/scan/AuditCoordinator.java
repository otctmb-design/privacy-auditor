package com.tct.auditor.scan;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.tct.auditor.core.AppInfo;
import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;
import com.tct.auditor.data.Db;
import com.tct.auditor.demo.DemoData;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The orchestrator. Screens send actions here; it runs checks on a background thread, saves the scan,
 * and publishes a new AuditState to listeners on the main thread.
 */
public final class AuditCoordinator {
    public interface Listener {
        void onState(AuditState s);
    }

    public static final String SCOPE_FULL = "FULL";

    private static AuditCoordinator instance;

    public static synchronized AuditCoordinator get(Context c) {
        if (instance == null) instance = new AuditCoordinator(c.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<Listener> listeners = new ArrayList<Listener>();
    private volatile AuditState state = AuditState.IDLE;

    private AuditCoordinator(Context app) {
        this.app = app;
    }

    public AuditState state() { return state; }

    public void addListener(Listener l) {
        listeners.add(l);
        l.onState(state);
    }

    public void removeListener(Listener l) { listeners.remove(l); }

    private void publish(final AuditState s) {
        state = s;
        main.post(new Runnable() {
            @Override
            public void run() {
                for (Listener l : new ArrayList<Listener>(listeners)) l.onState(s);
            }
        });
    }

    public boolean demoMode() {
        return "1".equals(Db.get(app).setting("demo", "0"));
    }

    public void setDemoMode(boolean on) {
        Db.get(app).setSetting("demo", on ? "1" : "0");
        publish(new AuditState(false, "", state.lastScanId, null));
    }

    /** One-tap Full Safe Audit. */
    public void runComprehensiveAudit() {
        run(null);
    }

    /** Runs one tool's checks. */
    public void runUtility(Utility u) {
        run(u);
    }

    private void run(final Utility only) {
        if (state.running) return;
        final boolean demo = demoMode();
        publish(new AuditState(true, demo ? "Running with pretend data..." : "Starting checks...", state.lastScanId, null));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String scope = only == null ? SCOPE_FULL : only.name();
                    String label = only == null ? "Full Safe Audit" : only.title;
                    Db db = Db.get(app);
                    long id;
                    if (demo) {
                        if (db.baselineFor(scope, true) == null) {
                            // Give Demo mode a "last week" trusted scan so "what changed" has something to show.
                            List<AuditFinding> base = only == null ? DemoData.baseline() : DemoData.baselineForUtility(only);
                            long b = db.saveScan(System.currentTimeMillis() - 7L * 24 * 3600 * 1000,
                                "Demo: trusted scan from last week", scope, true, base);
                            db.setBaseline(b);
                        }
                        List<AuditFinding> now = only == null ? DemoData.current() : DemoData.forUtility(only);
                        id = db.saveScan(System.currentTimeMillis(), "Demo: " + label, scope, true, now);
                    } else {
                        List<AuditFinding> found = runReal(only);
                        id = db.saveScan(System.currentTimeMillis(), label, scope, false, found);
                    }
                    publish(new AuditState(false, "Done", id, null));
                } catch (Throwable t) {
                    publish(new AuditState(false, "", state.lastScanId,
                        "Something went wrong while checking: " + t.getClass().getSimpleName()));
                }
            }
        });
    }

    private List<AuditFinding> runReal(Utility only) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        for (CheckSource s : Checks.all()) {
            if (only == null ? !s.inFullAudit() : s.utility() != only) continue;
            Gate g = s.gate(app);
            if (!g.ready()) {
                out.add(skipped(s.name(), s.utility(), g));
                continue;
            }
            final String name = s.name();
            publish(new AuditState(true, "Checking: " + name, state.lastScanId, null));
            try {
                out.addAll(s.run(app, new CheckSource.Progress() {
                    @Override
                    public void say(String message) {
                        publish(new AuditState(true, name + ": " + message, state.lastScanId, null));
                    }
                }));
            } catch (Throwable t) {
                out.add(skipped(name, s.utility(), "The check stopped early (" + t.getClass().getSimpleName()
                    + "). Try again in a moment."));
            }
        }
        // Tools whose real checks aren't in this build yet.
        for (Utility u : Utility.values()) {
            if (u == Utility.HISTORY || u.isBuilt()) continue;
            if (only != null && only != u) continue;
            out.add(new AuditFinding.Builder("notbuilt:" + u.name(), 32, u).severity(Severity.INFO)
                .confidence(Confidence.CONFIRMED).title(u.title + ": not in this version yet")
                .saw("The real checks for this tool arrive in build phase " + u.phase + ". This is version "
                    + AppInfo.VERSION + ".")
                .normal("Expected while the app is being built in phases.")
                .next("Turn on Demo mode to see what this tool will show.").build());
        }
        return out;
    }

    public static AuditFinding skipped(String name, Utility u, Gate g) {
        String next = g.kind == Gate.Kind.NEEDS_PERMISSION ? "Open " + u.title + " and tap Allow, then run it again."
            : g.kind == Gate.Kind.TURNED_OFF ? "Open " + u.title + " and use the button there to switch it on."
            : g.kind == Gate.Kind.UNSUPPORTED ? "Nothing to do. This phone can't run this check."
            : g.kind == Gate.Kind.NEEDS_AUTHORIZATION ? "Open " + u.title + " and confirm it's your network. Nothing is checked until you do."
            : "Open " + u.title + " to run it by itself.";
        return new AuditFinding.Builder("skipped:" + name, 32, u).severity(Severity.INFO)
            .confidence(Confidence.CONFIRMED).title("Skipped: " + name).saw(g.why)
            .normal("Some checks need a permission, hardware support or a setting switched on first.")
            .next(next).build();
    }

    public static AuditFinding skipped(String name, Utility u, String why) {
        return new AuditFinding.Builder("skipped:" + name, 32, u).severity(Severity.INFO)
            .confidence(Confidence.CONFIRMED).title("Skipped: " + name).saw(why)
            .normal("Some checks need a permission, hardware support or your OK first.")
            .next("Open " + u.title + " to run it by itself.").build();
    }
}
