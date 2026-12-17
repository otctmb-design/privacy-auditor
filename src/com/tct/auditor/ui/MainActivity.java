package com.tct.auditor.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.tct.auditor.core.AppInfo;
import com.tct.auditor.core.Guides;
import com.tct.auditor.core.Gate;
import com.tct.auditor.scan.Checks;
import com.tct.auditor.scan.CheckSource;
import com.tct.auditor.core.Layman;
import com.tct.auditor.core.Utility;
import com.tct.auditor.data.Db;
import com.tct.auditor.data.Reports;
import com.tct.auditor.data.ScanRecord;
import com.tct.auditor.scan.AuditCoordinator;
import com.tct.auditor.scan.AuditState;

import java.util.List;

/** Home screen: one-tap Full Safe Audit, the 7 tool cards, history. */
public class MainActivity extends Activity implements AuditCoordinator.Listener {
    private AuditCoordinator coord;
    private Button auditButton;
    private TextView status;
    private LinearLayout lastCard;
    private LinearLayout tools;
    private LinearLayout setupCard;
    private long shownScan = -1;
    private boolean waitingForResult;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        coord = AuditCoordinator.get(this);
        LinearLayout col = Ui.screen(this);

        col.addView(Ui.h1(this, "Privacy & Safety Auditor"));
        col.addView(Ui.sub(this, "Checks for trackers, risky Wi-Fi and risky apps. Everything stays on this phone."));

        LinearLayout demoRow = Ui.card(this);
        Switch demo = new Switch(this);
        demo.setText("Demo mode (pretend data)");
        demo.setTextColor(Ui.TEXT);
        demo.setTextSize(16);
        demo.setChecked(coord.demoMode());
        demo.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean on) {
                coord.setDemoMode(on);
                buildTools();
                refreshSetup();
                refreshLast();
            }
        });
        demoRow.addView(demo);
        demoRow.addView(Ui.sub(this, "Try every tool with made-up results. Pretend data is always labelled and kept apart from real scans."));
        col.addView(demoRow);

        auditButton = Ui.button(this, "Run Full Safe Audit", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                waitingForResult = true;
                coord.runComprehensiveAudit();
            }
        });
        auditButton.setTextSize(19);
        col.addView(auditButton);
        TextView what = Ui.text(this, "What does the Full Safe Audit do?", 14, 0xFFB39DDB, true);
        what.setPadding(0, Ui.dp(this, 8), 0, 0);
        what.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.showGuide(MainActivity.this, Guides.FULL_AUDIT);
            }
        });
        col.addView(what);
        status = Ui.sub(this, "");
        status.setPadding(0, Ui.dp(this, 6), 0, 0);
        col.addView(status);

        setupCard = new LinearLayout(this);
        setupCard.setOrientation(LinearLayout.VERTICAL);
        col.addView(setupCard);

        lastCard = Ui.card(this);
        col.addView(lastCard);

        col.addView(Ui.h2(this, "Tools"));
        tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        col.addView(tools);
        buildTools();

        col.addView(Ui.button(this, "History and reports", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, HistoryActivity.class));
            }
        }));
        col.addView(Ui.button(this, "Rules and privacy", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRules(false);
            }
        }));
        TextView ver = Ui.sub(this, "Version " + AppInfo.VERSION + ". No ads, no analytics, no cloud.");
        ver.setPadding(0, Ui.dp(this, 14), 0, 0);
        col.addView(ver);

        if (!"1".equals(Db.get(this).setting("rules_ok", "0"))) showRules(true);
    }

    private void showRules(final boolean firstRun) {
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle("Before you start").setMessage(Guides.RULES);
        if (firstRun) {
            d.setCancelable(false).setPositiveButton("I understand", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface di, int w) {
                    Db.get(MainActivity.this).setSetting("rules_ok", "1");
                }
            });
        } else {
            d.setPositiveButton("OK", null);
        }
        d.show();
    }

    private void buildTools() {
        tools.removeAllViews();
        boolean demo = coord.demoMode();
        for (final Utility u : Utility.values()) {
            LinearLayout card = Ui.card(this);
            LinearLayout top = Ui.row(this);
            TextView title = Ui.text(this, u.number + ". " + u.title, 17, Ui.TEXT, true);
            top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            if (!u.isBuilt()) top.addView(Ui.chip(this, demo ? "Demo only" : "Coming in phase " + u.phase, Ui.CARD2));
            card.addView(top);
            card.addView(Ui.sub(this, u.question));
            card.setClickable(true);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, UtilityActivity.class).putExtra("utility", u.name()));
                }
            });
            tools.addView(card);
        }
    }

    private void refreshLast() {
        lastCard.removeAllViews();
        boolean demo = coord.demoMode();
        ScanRecord last = null;
        List<ScanRecord> all = Db.get(this).list();
        for (ScanRecord r : all) {
            if (r.simulated == demo && AuditCoordinator.SCOPE_FULL.equals(r.scope) && !r.label.contains("last week")) {
                last = r;
                break;
            }
        }
        if (last == null) {
            lastCard.addView(Ui.text(this, "No Full Safe Audit yet", 16, Ui.TEXT, true));
            lastCard.addView(Ui.sub(this, demo ? "Tap Run Full Safe Audit to see a pretend result."
                : "Tap Run Full Safe Audit for your first check. The first result can become your trusted scan."));
            return;
        }
        final ScanRecord full = Db.get(this).load(last.id, true);
        shownScan = full.id;
        lastCard.addView(Ui.text(this, Layman.headline(full.findings), 16,
            Reports.worst(full.findings).color, true));
        lastCard.addView(Ui.sub(this, "Last audit " + Reports.date(full.time) + (full.simulated ? " (pretend)" : "")));
        lastCard.addView(Ui.body(this, Layman.summary(full.findings)));
        lastCard.addView(Ui.button(this, "Open result", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openResult(full.id);
            }
        }));
    }

    /** Lists checks that need a permission or a setting before the Full Safe Audit can run them. */
    private void refreshSetup() {
        setupCard.removeAllViews();
        if (coord.demoMode()) return;
        java.util.LinkedHashMap<Utility, Integer> waiting = new java.util.LinkedHashMap<Utility, Integer>();
        for (CheckSource s : Checks.all()) {
            if (!s.inFullAudit()) continue;
            Gate g = s.gate(this);
            if (g.kind != Gate.Kind.NEEDS_PERMISSION && g.kind != Gate.Kind.TURNED_OFF) continue;
            Integer n = waiting.get(s.utility());
            waiting.put(s.utility(), n == null ? 1 : n + 1);
        }
        if (waiting.isEmpty()) return;
        int total = 0;
        for (Integer n : waiting.values()) total += n;
        LinearLayout c = Ui.card(this);
        c.addView(Ui.text(this, total == 1 ? "1 check needs your OK first" : total + " checks need your OK first",
            16, Ui.TEXT, true));
        c.addView(Ui.sub(this, "Without it, the Full Safe Audit skips them. Each tool explains why it asks."));
        for (final Utility u : waiting.keySet()) {
            c.addView(Ui.button(this, "Set up " + u.title, false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, UtilityActivity.class).putExtra("utility", u.name()));
                }
            }));
        }
        setupCard.addView(c);
    }

    private void openResult(long id) {
        startActivity(new Intent(this, ResultActivity.class).putExtra("scan", id));
    }

    @Override
    public void onState(AuditState s) {
        auditButton.setEnabled(!s.running);
        auditButton.setText(s.running ? "Checking..." : "Run Full Safe Audit");
        status.setText(s.running ? s.message : "");
        if (s.error != null && waitingForResult) {
            waitingForResult = false;
            Toast.makeText(this, s.error, Toast.LENGTH_LONG).show();
        }
        if (!s.running && waitingForResult && s.lastScanId > 0) {
            waitingForResult = false;
            openResult(s.lastScanId);
        }
        if (!s.running) refreshLast();
    }

    @Override
    protected void onResume() {
        super.onResume();
        coord.addListener(this);
        buildTools();
        refreshSetup();
    }

    @Override
    protected void onPause() {
        super.onPause();
        coord.removeListener(this);
    }
}
