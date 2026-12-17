package com.tct.auditor.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.Toast;
import android.net.Uri;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.UtilityGuide;

import java.util.Map;

/** Small view helpers so every screen looks the same. Built in code, no layout files. */
public final class Ui {
    private Ui() {}

    public static final int BG = 0xFF121218;
    public static final int CARD = 0xFF1E1E28;
    public static final int CARD2 = 0xFF2A2A36;
    public static final int TEXT = 0xFFF2F2F6;
    public static final int SUB = 0xFFB4B4C2;
    public static final int ACCENT = 0xFF7C4DFF;

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Screen root: a scrolling column. Returns the column to add views to. */
    public static LinearLayout screen(Activity a) {
        ScrollView sv = new ScrollView(a);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 16);
        col.setPadding(p, p, p, dp(a, 40));
        sv.addView(col);
        a.setContentView(sv);
        return col;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.12f);
        return t;
    }

    public static TextView h1(Context c, String s) { return text(c, s, 24, TEXT, true); }
    public static TextView h2(Context c, String s) {
        TextView t = text(c, s, 18, TEXT, true);
        t.setPadding(0, dp(c, 18), 0, dp(c, 6));
        return t;
    }
    public static TextView body(Context c, String s) { return text(c, s, 15, TEXT, false); }
    public static TextView sub(Context c, String s) { return text(c, s, 13, SUB, false); }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(CARD, dp(c, 14)));
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 10);
        l.setLayoutParams(lp);
        return l;
    }

    public static Button button(Context c, String label, boolean primary, View.OnClickListener click) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(primary ? 0xFFFFFFFF : TEXT);
        b.setBackground(round(primary ? ACCENT : CARD2, dp(c, 12)));
        int p = dp(c, 12);
        b.setPadding(p, p, p, p);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 10);
        b.setLayoutParams(lp);
        return b;
    }

    /** Small rounded label, like "Pretend data" or "Sensor estimate". */
    public static TextView chip(Context c, String s, int bg) {
        TextView t = text(c, s, 12, 0xFFFFFFFF, true);
        t.setBackground(round(bg, dp(c, 10)));
        int h = dp(c, 8), v = dp(c, 3);
        t.setPadding(h, v, h, v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(c, 6);
        t.setLayoutParams(lp);
        return t;
    }

    public static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private static TextView labelled(Context c, String label, String value) {
        TextView t = body(c, label + " " + value);
        t.setPadding(0, dp(c, 6), 0, 0);
        return t;
    }

    /** A finding card: plain English first, raw details folded underneath (capability 37). */
    public static View findingCard(final Context c, AuditFinding f, String changeTag) {
        LinearLayout outer = new LinearLayout(c);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setBackground(round(CARD, dp(c, 14)));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(c, 10);
        outer.setLayoutParams(olp);

        View strip = new View(c);
        strip.setBackground(round(f.severity.color, dp(c, 4)));
        outer.addView(strip, new LinearLayout.LayoutParams(dp(c, 6), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 12);
        col.setPadding(p, p, p, p);
        outer.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        col.addView(text(c, f.title, 16, TEXT, true));
        LinearLayout chips = row(c);
        chips.setPadding(0, dp(c, 6), 0, 0);
        chips.addView(chip(c, f.severity.label, f.severity.color));
        chips.addView(chip(c, f.confidence.label, CARD2));
        if (changeTag != null) chips.addView(chip(c, changeTag, ACCENT));
        if (f.simulated) chips.addView(chip(c, "Pretend data", 0xFF5D4037));
        col.addView(chips);

        col.addView(labelled(c, "What we saw:", f.whatWeSaw));
        col.addView(labelled(c, "Is it normal?", f.isItNormal));
        TextView next = labelled(c, "Next step:", f.nextStep);
        next.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(next);

        final StringBuilder det = new StringBuilder();
        det.append("How sure: ").append(f.confidence.label).append(". ").append(f.confidence.meaning);
        for (Map.Entry<String, String> e : f.evidence.entrySet()) {
            det.append('\n').append(e.getKey()).append(": ").append(e.getValue());
        }
        det.append("\nCheck #").append(f.capability).append(" · ").append(f.utility.title);
        final TextView details = text(c, det.toString(), 12, SUB, false);
        details.setTypeface(Typeface.MONOSPACE);
        details.setTextIsSelectable(true);
        details.setVisibility(View.GONE);
        details.setPadding(0, dp(c, 6), 0, 0);
        final TextView toggle = text(c, "Show technical details", 13, 0xFFB39DDB, true);
        toggle.setPadding(0, dp(c, 10), 0, 0);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = details.getVisibility() != View.VISIBLE;
                details.setVisibility(show ? View.VISIBLE : View.GONE);
                toggle.setText(show ? "Hide technical details" : "Show technical details");
            }
        });
        final String pkg = f.evidence.get("package");
        if (pkg != null && !f.simulated && c instanceof Activity) {
            Button open = button(c, "Open app settings", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        c.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + pkg)));
                    } catch (Exception e) {
                        Toast.makeText(c, "That app is no longer installed.", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            col.addView(open);
        }
        col.addView(toggle);
        col.addView(details);
        return outer;
    }

    /** The "What This Tool Does" card (four sections). */
    public static LinearLayout guideCard(Context c, UtilityGuide g) {
        LinearLayout card = card(c);
        card.addView(text(c, "What this tool does", 17, TEXT, true));
        section(c, card, "In plain English", g.purpose);
        section(c, card, "When to use it", bullets(g.whenToUse));
        section(c, card, "What it can't do", bullets(g.cannotDo));
        section(c, card, "How sure the answers are", g.confidence);
        return card;
    }

    private static void section(Context c, LinearLayout card, String head, String text) {
        TextView h = text(c, head, 14, 0xFFB39DDB, true);
        h.setPadding(0, dp(c, 10), 0, dp(c, 2));
        card.addView(h);
        card.addView(body(c, text));
    }

    public static String bullets(String[] items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("• ").append(s);
        }
        return sb.toString();
    }

    public static void showGuide(Activity a, UtilityGuide g) {
        ScrollView sv = new ScrollView(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 8);
        col.setPadding(p, p, p, p);
        col.addView(guideCard(a, g));
        sv.addView(col);
        new AlertDialog.Builder(a).setTitle(g.title).setView(sv).setPositiveButton("Got it", null).show();
    }

    public static void ellipsize(TextView t, int lines) {
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }
}
