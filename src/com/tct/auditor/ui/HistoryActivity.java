package com.tct.auditor.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import com.tct.auditor.data.Db;
import com.tct.auditor.data.Reports;
import com.tct.auditor.data.ScanRecord;

import java.util.List;

/** Every saved scan, newest first. Tap to open, hold to delete. */
public class HistoryActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("History and reports");
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        LinearLayout col = Ui.screen(this);
        col.addView(Ui.h1(this, "History"));
        col.addView(Ui.sub(this, "Saved only on this phone. Tap a scan to open it or save a report. "
            + "Press and hold a scan to delete it."));
        final Db db = Db.get(this);
        List<ScanRecord> scans = db.list();
        if (scans.isEmpty()) {
            LinearLayout c = Ui.card(this);
            c.addView(Ui.body(this, "No scans yet. Run the Full Safe Audit from the home screen, "
                + "or turn on Demo mode to try it with pretend data."));
            col.addView(c);
            return;
        }
        for (final ScanRecord s : scans) {
            LinearLayout c = Ui.card(this);
            c.addView(Ui.text(this, s.label, 16, Ui.TEXT, true));
            c.addView(Ui.sub(this, Reports.date(s.time) + "  ·  " + ResultActivity.scopeName(s.scope)
                + "  ·  " + db.findingCount(s.id) + " findings"));
            LinearLayout chips = Ui.row(this);
            if (s.simulated) chips.addView(Ui.chip(this, "Demo", Ui.CARD2));
            if (s.baseline) chips.addView(Ui.chip(this, "Trusted", 0xFF2E7D32));
            if (chips.getChildCount() > 0) c.addView(chips);
            c.setClickable(true);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(HistoryActivity.this, ResultActivity.class).putExtra("scan", s.id));
                }
            });
            c.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    confirm("Delete this scan?", "\"" + s.label + "\" will be removed from this phone.",
                        new Runnable() {
                            @Override
                            public void run() {
                                db.delete(s.id);
                                build();
                            }
                        });
                    return true;
                }
            });
            col.addView(c);
        }
        col.addView(Ui.button(this, "Delete all history", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirm("Delete all history?", "Every saved scan and your trusted scans will be removed from this phone. "
                    + "This can't be undone.", new Runnable() {
                    @Override
                    public void run() {
                        db.deleteAll();
                        build();
                    }
                });
            }
        }));
    }

    private void confirm(String title, String msg, final Runnable yes) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    yes.run();
                }
            })
            .setNegativeButton("Cancel", null).show();
    }
}
