package com.tct.auditor.scan;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Check 6: the gadgets this phone is paired with. Reads the list only; never pairs or connects. */
public final class PairedDevicesCheck implements CheckSource, Fixable {
    private static final Utility U = Utility.PHONE;

    @Override public String name() { return "Paired Bluetooth devices"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return true; }

    private static BluetoothAdapter adapter(Context c) {
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    @Override
    public Gate gate(Context c) {
        if (!c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) {
            return Gate.unsupported("This phone has no Bluetooth.");
        }
        if (Build.VERSION.SDK_INT >= 31
            && c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return Gate.needsPermission("To list your paired gadgets, Android needs your OK for \"Nearby devices\". "
                + "This app never connects to them.", Manifest.permission.BLUETOOTH_CONNECT);
        }
        BluetoothAdapter a = adapter(c);
        if (a == null || !a.isEnabled()) return Gate.turnedOff("Bluetooth is off, so the paired list can't be read.");
        return Gate.READY;
    }

    @Override public String fixLabel() { return "Open Bluetooth settings"; }
    @Override public Intent fixIntent(Context c) { return new Intent(Settings.ACTION_BLUETOOTH_SETTINGS); }

    @Override
    public List<AuditFinding> run(Context c, Progress p) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        BluetoothAdapter a = adapter(c);
        Set<BluetoothDevice> bonded = a.getBondedDevices();
        List<String> names = new ArrayList<String>();
        if (bonded != null) {
            for (BluetoothDevice d : bonded) {
                String n = d.getName();
                names.add(n == null || n.isEmpty() ? "(no name)" : n);
            }
        }
        AuditFinding.Builder b = new AuditFinding.Builder("bt:paired", 6, U).title("Paired Bluetooth gadgets")
            .ev("Count", names.size());
        if (!names.isEmpty()) b.ev("Names", DevicePostureCheck.join(names));
        if (names.isEmpty()) {
            out.add(b.severity(Severity.GOOD).saw("This phone isn't paired with any Bluetooth gadgets.")
                .normal("Fine.").next("Nothing to do.").build());
        } else {
            out.add(b.severity(Severity.INFO)
                .saw("This phone is paired with " + names.size() + (names.size() == 1 ? " gadget." : " gadgets."))
                .normal("Normal for headphones, watches, cars and speakers. A gadget you don't know could listen in or track you.")
                .next("Open Bluetooth settings and remove any name you don't recognise.").build());
        }
        out.add(new AuditFinding.Builder("bt:patch", 6, U).severity(Severity.INFO).title("Bluetooth security fixes")
            .saw("Bluetooth fixes come with the phone's security update (" + Build.VERSION.SECURITY_PATCH + ").")
            .normal("Bluetooth bugs get fixed in the monthly security updates.")
            .next("Keep the phone updated. Turn Bluetooth off in crowded places if you don't need it.")
            .ev("Security patch", Build.VERSION.SECURITY_PATCH).build());
        return out;
    }
}
