package com.tct.auditor.ui;

import android.app.Activity;
import android.content.Intent;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.scan.TagReader;

import java.util.List;

/** Tag and Card Reader screen. Reads while this screen is open, using Android's NFC reader mode. */
public class TagActivity extends Activity {
    private LinearLayout results;
    private NfcAdapter nfc;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = Ui.screen(this);
        col.addView(Ui.h1(this, "Tag and card reader"));
        col.addView(Ui.sub(this, "Hold a tag, sticker or card flat against the back of your phone. The app only reads. "
            + "It never writes to tags, never opens links, and never reads card numbers, PINs or security codes."));
        nfc = NfcAdapter.getDefaultAdapter(this);
        LinearLayout state = Ui.card(this);
        if (nfc == null) {
            state.addView(Ui.body(this, "This phone has no NFC chip, so it can't read tags."));
        } else if (!nfc.isEnabled()) {
            state.addView(Ui.body(this, "NFC is off. Turn it on to read a tag, then come back."));
            state.addView(Ui.button(this, "Open NFC settings", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ToolScreens.open(TagActivity.this, new Intent(Settings.ACTION_NFC_SETTINGS));
                }
            }));
        } else {
            state.addView(Ui.body(this, "Ready. Hold something to the back of the phone now."));
        }
        col.addView(state);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        col.addView(results);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nfc == null || !nfc.isEnabled()) return;
        int flags = NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B | NfcAdapter.FLAG_READER_NFC_F
            | NfcAdapter.FLAG_READER_NFC_V;
        nfc.enableReaderMode(this, new NfcAdapter.ReaderCallback() {
            @Override
            public void onTagDiscovered(Tag tag) {
                final List<AuditFinding> found = TagReader.read(tag);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        results.removeAllViews();
                        results.addView(Ui.h2(TagActivity.this, "What this tag holds"));
                        for (AuditFinding f : found) results.addView(Ui.findingCard(TagActivity.this, f, null));
                    }
                });
            }
        }, flags, null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfc != null) {
            try { nfc.disableReaderMode(this); } catch (Exception ignored) { }
        }
    }
}
