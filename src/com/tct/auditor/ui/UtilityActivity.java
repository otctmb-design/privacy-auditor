package com.tct.auditor.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tct.auditor.core.Capabilities;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Guides;
import com.tct.auditor.core.Utility;
import com.tct.auditor.scan.AuditCoordinator;
import com.tct.auditor.scan.AuditState;
import com.tct.auditor.scan.CheckSource;
import com.tct.auditor.scan.Checks;

import java.util.ArrayList;
import java.util.List;

/** One tool: its explainer card, the checks it holds, and a Run button. */
public class UtilityActivity extends Activity implements AuditCoordinator.Listener {
    private Utility u;
    private AuditCoordinator coord;
    private Button run;
    private TextView status;
    private LinearLayout gates;
    private boolean waiting;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        u = Utility.parse(getIntent().getStringExtra("utility"));
        coord = AuditCoordinator.get(this);
        setTitle(u.title);
        LinearLayout col = Ui.screen(this);
        col.addView(Ui.h1(this, u.title));
        col.addView(Ui.sub(this, u.question));

        col.addView(Ui.guideCard(this, Guides.forUtility(u)));

        if (u == Utility.HISTORY) {
            col.addView(Ui.button(this, "Open history and reports", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(UtilityActivity.this, HistoryActivity.class));
                }
            }));
        } else {
            run = Ui.button(this, "", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onRun();
                }
            });
            col.addView(run);
            status = Ui.sub(this, "");
            status.setPadding(0, Ui.dp(this, 6), 0, 0);
            col.addView(status);
            gates = new LinearLayout(this);
            gates.setOrientation(LinearLayout.VERTICAL);
            col.addView(gates);
            View extra = ToolScreens.extra(this, u);
            if (extra != null) col.addView(extra);
        }

        col.addView(Ui.h2(this, "Checks in this tool"));
        LinearLayout list = Ui.card(this);
        for (int cap : Capabilities.forUtility(u)) {
            TextView t = Ui.body(this, "#" + cap + "  " + Capabilities.name(cap));
            t.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            list.addView(t);
        }
        if (!u.isBuilt()) {
            list.addView(Ui.sub(this, "\nThe real versions of these checks arrive in build phase " + u.phase
                + ". Demo mode shows what they will look like."));
        }
        col.addView(list);
    }

    private List<CheckSource> sources() {
        List<CheckSource> l = new ArrayList<CheckSource>();
        for (CheckSource s : Checks.all()) if (s.utility() == u) l.add(s);
        return l;
    }

    private void refreshGates() {
        if (gates == null) return;
        gates.removeAllViews();
        if (coord.demoMode()) return;
        java.util.Set<String> shown = new java.util.HashSet<String>();
        for (final CheckSource s : sources()) {
            final Gate g = s.gate(this);
            if (g.ready()) continue;
            if (!shown.add(g.kind + g.why)) continue;
            LinearLayout card = Ui.card(this);
            card.addView(Ui.text(this, s.name(), 15, Ui.TEXT, true));
            card.addView(Ui.body(this, g.why));
            if (g.kind == Gate.Kind.NEEDS_PERMISSION && g.permissions.length > 0) {
                card.addView(Ui.button(this, "Allow", false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Perms.request(UtilityActivity.this, g.permissions);
                    }
                }));
            } else if (g.kind == Gate.Kind.NEEDS_AUTHORIZATION || g.kind == Gate.Kind.TURNED_OFF) {
                View fix = ToolScreens.fixButton(this, s, g);
                if (fix != null) card.addView(fix);
            }
            gates.addView(card);
        }
    }

    private void onRun() {
        boolean demo = coord.demoMode();
        if (!demo && !u.isBuilt()) {
            Toast.makeText(this, "Real checks for this tool arrive in phase " + u.phase + ". Turn on Demo mode to try it.",
                Toast.LENGTH_LONG).show();
            return;
        }
        waiting = true;
        coord.runUtility(u);
    }

    @Override
    public void onState(AuditState s) {
        if (run == null) return;
        boolean demo = coord.demoMode();
        run.setEnabled(!s.running);
        if (s.running) run.setText("Checking...");
        else if (demo) run.setText("Run with pretend data");
        else if (u.isBuilt()) run.setText("Run " + u.title);
        else run.setText("Coming in phase " + u.phase);
        status.setText(s.running ? s.message : (demo ? "Demo mode is on." : ""));
        if (!s.running && waiting) {
            waiting = false;
            if (s.error != null) Toast.makeText(this, s.error, Toast.LENGTH_LONG).show();
            else if (s.lastScanId > 0) {
                startActivity(new Intent(this, ResultActivity.class).putExtra("scan", s.lastScanId));
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        refreshGates();
    }

    @Override
    protected void onResume() {
        super.onResume();
        coord.addListener(this);
        refreshGates();
    }

    @Override
    protected void onPause() {
        super.onPause();
        coord.removeListener(this);
    }
}
