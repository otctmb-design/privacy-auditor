package com.tct.auditor.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Utility;
import com.tct.auditor.scan.CertCheck;
import com.tct.auditor.scan.CheckSource;
import com.tct.auditor.scan.Authorizable;
import com.tct.auditor.scan.Fixable;
import com.tct.auditor.scan.Lan;

/** Tool-specific buttons shown under a tool's Run button. */
final class ToolScreens {
    private ToolScreens() {}

    static View extra(final Activity a, Utility u) {
        if (u == Utility.WIFI) return wifi(a);
        if (u == Utility.PHONE) return phone(a);
        if (u == Utility.RADAR) return radar(a);
        if (u == Utility.LAN) return lan(a);
        if (u == Utility.TAGS) return opener(a, "Tag and card reader", "Hold a tag, sticker or contactless card to the back "
            + "of your phone to see what's on it. Read only.", "Open tag reader", TagActivity.class);
        if (u == Utility.SWEEP) return opener(a, "Live room sweep", "Magnet meter, lens finder with the flashlight, live phone "
            + "signal and a live sound view. Nothing is recorded.", "Open room sweep", SweepActivity.class);
        return null;
    }

    static View fixButton(final Activity a, CheckSource s, Gate g) {
        if (g.kind == Gate.Kind.NEEDS_AUTHORIZATION && s instanceof Authorizable) {
            final Authorizable au = (Authorizable) s;
            return Ui.button(a, "This is my network", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmNetwork(a, au);
                }
            });
        }
        if (!(s instanceof Fixable)) return null;
        final Fixable f = (Fixable) s;
        return Ui.button(a, f.fixLabel(), false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(a, f.fixIntent(a));
            }
        });
    }

    /** Capability 31: the reminder comes first, and nothing active runs until you say yes. */
    static void confirmNetwork(final Activity a, final Authorizable au) {
        new AlertDialog.Builder(a)
            .setTitle("Is this your network?")
            .setMessage(au.reminder(a))
            .setPositiveButton("Yes, it's mine", new android.content.DialogInterface.OnClickListener() {
                @Override
                public void onClick(android.content.DialogInterface d, int w) {
                    au.authorize(a, true);
                    a.recreate();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private static View lan(final Activity a) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.text(a, "Your network", 15, Ui.TEXT, true));
        final Lan.Net n = Lan.current(a);
        if (n == null) {
            card.addView(Ui.sub(a, "Not on Wi-Fi right now. Join your home Wi-Fi to map it."));
            return card;
        }
        final boolean ok = Lan.authorized(a, n);
        card.addView(Ui.body(a, n.label()));
        card.addView(Ui.sub(a, ok
            ? "You confirmed this is your network. Run looks for devices. The open-door check runs only from this "
                + "screen, never in the full audit."
            : "Not confirmed yet. Nothing is checked on this network until you confirm it's yours."));
        card.addView(Ui.button(a, ok ? "Stop checking this network" : "This is my network", !ok, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ok) {
                    Lan.authorize(a, n, false);
                    a.recreate();
                } else {
                    confirmNetwork(a, new Authorizable() {
                        @Override public String reminder(Context c) { return "Network: " + n.label() + "\n\n" + Lan.REMINDER; }
                        @Override public void authorize(Context c, boolean yes) { Lan.authorize(c, n, yes); }
                    });
                }
            }
        }));
        return card;
    }

    static void open(Activity a, Intent i) {
        try {
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "This phone doesn't have that settings screen.", Toast.LENGTH_LONG).show();
        }
    }

    private static View opener(final Activity a, String title, String note, String button, final Class<?> screen) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.text(a, title, 15, Ui.TEXT, true));
        card.addView(Ui.sub(a, note));
        card.addView(Ui.button(a, button, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivity(new Intent(a, screen));
            }
        }));
        return card;
    }

    private static View radar(final Activity a) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.text(a, "Live radar and follow-me mode", 15, Ui.TEXT, true));
        card.addView(Ui.sub(a, "See every gadget around you, check a tracker's raw signal, and turn on follow-me mode "
            + "for a walk, drive or trip."));
        card.addView(Ui.button(a, "Open live radar", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.startActivity(new Intent(a, RadarActivity.class));
            }
        }));
        return card;
    }

    private static View phone(final Activity a) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.text(a, "Shortcuts", 15, Ui.TEXT, true));
        card.addView(Ui.sub(a, "Android's own Privacy dashboard shows which apps used the camera, mic and location "
            + "recently. Apps can't read that history, so it opens there."));
        card.addView(Ui.button(a, "Open Privacy settings", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(a, new Intent(Build.VERSION.SDK_INT >= 29 ? Settings.ACTION_PRIVACY_SETTINGS : Settings.ACTION_SECURITY_SETTINGS));
            }
        }));
        card.addView(Ui.button(a, "Open Security settings", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(a, new Intent(Settings.ACTION_SECURITY_SETTINGS));
            }
        }));
        card.addView(Ui.button(a, "Open app list", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(a, new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
            }
        }));
        return card;
    }

    private static View wifi(final Activity a) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.text(a, "Check a website's lock", 15, Ui.TEXT, true));
        card.addView(Ui.sub(a, "Opens one secure connection to the site you type and shows who vouches for it. "
            + "Use it on public Wi-Fi to spot tampering. This is the only part of the app that goes online, "
            + "and only when you tap Check."));
        final EditText site = new EditText(a);
        site.setText("google.com");
        site.setTextColor(Ui.TEXT);
        site.setSingleLine(true);
        site.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        site.setImeOptions(EditorInfo.IME_ACTION_DONE);
        card.addView(site);
        card.addView(Ui.button(a, "Check", false, new View.OnClickListener() {
            @Override
            public void onClick(final View v) {
                final String host = site.getText().toString();
                v.setEnabled(false);
                Toast.makeText(a, "Checking " + host + "...", Toast.LENGTH_SHORT).show();
                final Handler main = new Handler(Looper.getMainLooper());
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final AuditFinding f = CertCheck.check(host);
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                v.setEnabled(true);
                                if (a.isFinishing()) return;
                                showFinding(a, f);
                            }
                        });
                    }
                }).start();
            }
        }));
        card.addView(Ui.text(a, "Clipboard", 15, Ui.TEXT, true));
        card.addView(Ui.sub(a, "Apps you open can read what you copied. Clear it after copying a password or code."));
        card.addView(Ui.button(a, "Clear clipboard", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cb = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                try {
                    if (Build.VERSION.SDK_INT >= 28) cb.clearPrimaryClip();
                    else cb.setPrimaryClip(android.content.ClipData.newPlainText("", ""));
                    Toast.makeText(a, "Clipboard cleared.", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(a, "Couldn't clear the clipboard.", Toast.LENGTH_SHORT).show();
                }
            }
        }));
        card.addView(Ui.button(a, "Open Private DNS settings", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(a, new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            }
        }));
        return card;
    }

    static void showFinding(Activity a, AuditFinding f) {
        ScrollView sv = new ScrollView(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 12);
        col.setPadding(p, 0, p, p);
        col.addView(Ui.findingCard(a, f, null));
        sv.addView(col);
        new AlertDialog.Builder(a).setView(sv).setPositiveButton("OK", null).show();
    }
}
