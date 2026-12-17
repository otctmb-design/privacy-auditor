package com.tct.auditor.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.BaselineDiff;
import com.tct.auditor.core.Layman;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;
import com.tct.auditor.data.Db;
import com.tct.auditor.data.PdfReport;
import com.tct.auditor.data.Reports;
import com.tct.auditor.data.ScanRecord;
import com.tct.auditor.scan.AuditCoordinator;

import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.List;

/** One saved scan: headline, what changed, every finding, and export. */
public class ResultActivity extends Activity {
    private static final int REQ_JSON = 1, REQ_CSV = 2, REQ_HTML = 3, REQ_PDF = 4;
    private ScanRecord scan;
    private BaselineDiff diff;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("Result");
        build();
    }

    private void build() {
        long id = getIntent().getLongExtra("scan", -1);
        Db db = Db.get(this);
        scan = db.load(id, true);
        LinearLayout col = Ui.screen(this);
        if (scan == null) {
            col.addView(Ui.body(this, "This result was deleted."));
            return;
        }
        diff = diffFor(db, scan);
        List<AuditFinding> list = Reports.sorted(scan.findings);
        Severity worst = Reports.worst(list);

        TextView head = Ui.h1(this, Layman.headline(list));
        head.setTextColor(worst.color);
        col.addView(head);
        col.addView(Ui.body(this, Layman.summary(list)));
        col.addView(Ui.sub(this, scan.label + "\n" + Reports.date(scan.time)));
        LinearLayout chips = Ui.row(this);
        if (scan.simulated) chips.addView(Ui.chip(this, "Pretend data (demo)", Ui.CARD2));
        if (scan.baseline) chips.addView(Ui.chip(this, "Your trusted scan", 0xFF2E7D32));
        if (chips.getChildCount() > 0) col.addView(chips);

        // What changed
        col.addView(Ui.h2(this, "What changed"));
        LinearLayout changes = Ui.card(this);
        if (diff == null) {
            changes.addView(Ui.body(this, "This is your first scan of this kind, so there is nothing to compare yet. "
                + "Tap \"Save as my trusted scan\" below so later scans can show what changed."));
        } else {
            changes.addView(Ui.body(this, diff.summary()));
            for (AuditFinding f : diff.removed) {
                changes.addView(Ui.sub(this, "Gone now: " + f.title));
            }
        }
        col.addView(changes);

        if (!scan.baseline) {
            col.addView(Ui.button(this, "Save as my trusted scan", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Db.get(ResultActivity.this).setBaseline(scan.id);
                    Toast.makeText(ResultActivity.this,
                        "Saved. Later scans will compare against this one.", Toast.LENGTH_LONG).show();
                    build();
                }
            }));
        }

        // Findings
        col.addView(Ui.h2(this, "Findings (" + list.size() + ")"));
        for (AuditFinding f : list) {
            col.addView(Ui.findingCard(this, f, tag(f)));
        }

        // Export
        col.addView(Ui.h2(this, "Save a report"));
        col.addView(Ui.sub(this, "Reports stay on your phone. You pick where each file is saved. Nothing is uploaded."));
        LinearLayout ex = Ui.row(this);
        ex.addView(exportButton("PDF", REQ_PDF));
        ex.addView(exportButton("Web page", REQ_HTML));
        col.addView(ex);
        LinearLayout ex2 = Ui.row(this);
        ex2.addView(exportButton("Spreadsheet (CSV)", REQ_CSV));
        ex2.addView(exportButton("Data (JSON)", REQ_JSON));
        col.addView(ex2);
    }

    static BaselineDiff diffFor(Db db, ScanRecord scan) {
        ScanRecord base = db.baselineFor(scan.scope, scan.simulated);
        if (base != null && base.id != scan.id) {
            return BaselineDiff.compute(base.findings, scan.findings,
                "your trusted scan (" + Reports.date(base.time) + ")");
        }
        ScanRecord prev = db.previous(scan.id, scan.scope, scan.simulated);
        if (prev != null) {
            return BaselineDiff.compute(prev.findings, scan.findings, "the last scan (" + Reports.date(prev.time) + ")");
        }
        return null;
    }

    private String tag(AuditFinding f) {
        if (diff == null) return null;
        for (AuditFinding a : diff.added) if (a.key.equals(f.key)) return "New";
        for (AuditFinding[] p : diff.changed) if (p[1].key.equals(f.key)) return "Changed";
        return null;
    }

    private View exportButton(String label, final int req) {
        View v = Ui.button(this, label, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String ext = req == REQ_PDF ? "pdf" : req == REQ_HTML ? "html" : req == REQ_CSV ? "csv" : "json";
                String mime = req == REQ_PDF ? "application/pdf" : req == REQ_HTML ? "text/html"
                    : req == REQ_CSV ? "text/csv" : "application/json";
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(mime);
                i.putExtra(Intent.EXTRA_TITLE, "privacy-audit-" + Reports.fileStamp(scan.time) + "." + ext);
                try {
                    startActivityForResult(i, req);
                } catch (Exception e) {
                    Toast.makeText(ResultActivity.this, "This phone has no file picker.", Toast.LENGTH_LONG).show();
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Ui.dp(this, 6);
        v.setLayoutParams(lp);
        return v;
    }

    @Override
    protected void onActivityResult(final int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null || scan == null) return;
        final Uri uri = data.getData();
        final ScanRecord s = scan;
        final BaselineDiff d = diff;
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                OutputStream os = null;
                try {
                    os = getContentResolver().openOutputStream(uri, "wt");
                    if (os == null) throw new java.io.IOException("Could not open the file");
                    if (req == REQ_PDF) {
                        PdfReport.write(Reports.plainLines(s, d), os);
                    } else {
                        String text = req == REQ_HTML ? Reports.html(s, d)
                            : req == REQ_CSV ? Reports.csv(s, d) : Reports.json(s, d);
                        os.write(text.getBytes(Charset.forName("UTF-8")));
                    }
                    msg = "Report saved.";
                } catch (Exception e) {
                    msg = "Could not save the report: " + e.getMessage();
                } finally {
                    try { if (os != null) os.close(); } catch (Exception ignored) { }
                }
                final String m = msg;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(ResultActivity.this, m, Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    static String scopeName(String scope) {
        if (AuditCoordinator.SCOPE_FULL.equals(scope)) return "Full Safe Audit";
        try {
            return Utility.valueOf(scope).title;
        } catch (Exception e) {
            return scope;
        }
    }
}
