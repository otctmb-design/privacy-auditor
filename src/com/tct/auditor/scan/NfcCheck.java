package com.tct.auditor.scan;

import android.content.Context;
import android.content.Intent;
import android.nfc.NfcAdapter;
import android.provider.Settings;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.List;

/** Tag and Card Reader's part of the audit: is NFC on? Reading a tag happens on the reader screen. */
public final class NfcCheck implements CheckSource, Fixable {
    @Override public String name() { return "NFC"; }
    @Override public Utility utility() { return Utility.TAGS; }
    @Override public boolean inFullAudit() { return true; }

    @Override
    public Gate gate(Context c) {
        if (NfcAdapter.getDefaultAdapter(c) == null) return Gate.unsupported("This phone has no NFC chip.");
        return Gate.READY;
    }

    @Override public String fixLabel() { return "Open NFC settings"; }
    @Override public Intent fixIntent(Context c) { return new Intent(Settings.ACTION_NFC_SETTINGS); }

    @Override
    public List<AuditFinding> run(Context c, Progress p) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        NfcAdapter a = NfcAdapter.getDefaultAdapter(c);
        boolean on = a != null && a.isEnabled();
        AuditFinding.Builder b = new AuditFinding.Builder("nfc:state", 19, Utility.TAGS).confidence(Confidence.CONFIRMED)
            .severity(Severity.INFO).title("NFC is " + (on ? "on" : "off")).ev("NFC", on ? "on" : "off");
        if (on) {
            b.saw("NFC is on. It only works when something touches the back of your phone, about 4 cm away or closer.")
                .normal("Normal. Tap-to-pay needs it.")
                .next("Nothing to do. Turn it off in settings if you never tap to pay or read tags.");
        } else {
            b.saw("NFC is off.").normal("Fine. Nothing can read or talk to your phone over NFC.")
                .next("Turn it on only when you want to tap to pay or use Tag and Card Reader.");
        }
        out.add(b.build());
        return out;
    }
}
