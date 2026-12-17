package com.tct.auditor.scan;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.telephony.CellSignalStrength;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.List;

/**
 * Room Sweep's quick reading (capabilities 28-30). The live tools are on the Room Sweep screen.
 * Every result is a sensor estimate: a hint about where to look, never proof.
 */
public final class SweepCheck implements CheckSource {
    private static final Utility U = Utility.SWEEP;

    @Override public String name() { return "Quick room reading"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return false; }
    @Override public Gate gate(Context c) { return Gate.READY; }

    @Override
    public List<AuditFinding> run(Context c, Progress p) throws Exception {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        p.say("Reading the magnet sensor...");
        out.add(magnet(c));
        out.add(lens(c));
        out.add(signal(c));
        return out;
    }

    /** Average magnetic field strength over about 1.5 seconds, in microtesla. Returns -1 if there's no sensor. */
    public static float readField(Context c, long ms) throws InterruptedException {
        SensorManager sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        Sensor s = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        if (s == null) return -1;
        final float[] sum = new float[2];
        HandlerThread t = new HandlerThread("magnet");
        t.start();
        SensorEventListener l = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent e) {
                float m = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
                synchronized (sum) { sum[0] += m; sum[1]++; }
            }
            @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
        };
        sm.registerListener(l, s, SensorManager.SENSOR_DELAY_GAME, new Handler(t.getLooper()));
        Thread.sleep(ms);
        sm.unregisterListener(l);
        t.quitSafely();
        synchronized (sum) { return sum[1] == 0 ? -1 : sum[0] / sum[1]; }
    }

    private AuditFinding magnet(Context c) throws InterruptedException {
        float f = readField(c, 1500);
        AuditFinding.Builder b = new AuditFinding.Builder("sweep:magnet", 28, U).confidence(Confidence.SENSOR_ESTIMATE)
            .title("Magnet meter");
        if (f < 0) {
            return b.severity(Severity.INFO).saw("This phone has no magnet sensor, so the magnet meter can't work.")
                .normal("Rare, but some budget phones leave it out.").next("Use the lens finder and your eyes instead.").build();
        }
        b.ev("Field where the phone is", Math.round(f) + " microtesla").ev("Earth's field is usually", "25 to 65 microtesla");
        if (f > 100) {
            return b.severity(Severity.CHECK).saw("The magnet reading right where your phone is: " + Math.round(f) + " microtesla, well above normal.")
                .normal("Usually a speaker, magnet, laptop, metal desk or wiring close by.")
                .next("Open Room Sweep and use the live magnet meter to move around and find the spot that peaks.").build();
        }
        return b.severity(Severity.INFO).saw("The magnet reading right where your phone is: " + Math.round(f) + " microtesla, which is normal.")
            .normal("Normal for a spot with no electronics close by.")
            .next("Open Room Sweep and slowly sweep the live magnet meter over smoke alarms, clocks, chargers and vents.").build();
    }

    public static String torchCamera(Context c) {
        try {
            CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Boolean flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(flash) && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private AuditFinding lens(Context c) {
        boolean torch = torchCamera(c) != null;
        AuditFinding.Builder b = new AuditFinding.Builder("sweep:lens", 29, U).confidence(Confidence.SENSOR_ESTIMATE)
            .severity(Severity.INFO).title("Lens and infrared helper").ev("Flashlight", torch ? "yes" : "no");
        return b.saw(torch ? "Your phone's flashlight can be used to look for hidden camera lenses."
                : "Your phone has no flashlight, so use a separate torch for the lens search.")
            .normal("Camera lenses reflect light straight back as a small steady glint.")
            .next("Open Room Sweep, turn the lights off and follow the lens-finder steps.").build();
    }

    private AuditFinding signal(Context c) {
        AuditFinding.Builder b = new AuditFinding.Builder("sweep:signal", 30, U).confidence(Confidence.SENSOR_ESTIMATE)
            .severity(Severity.INFO).title("Phone signal here");
        int[] s = readSignal(c);
        if (s == null) {
            return b.saw(Build.VERSION.SDK_INT < 28 ? "Live phone signal needs Android 9 or newer."
                    : "No phone signal reading (no SIM, or the phone is in airplane mode).")
                .normal("Fine. The sound monitor in Room Sweep still works.").next("Nothing to do.").build();
        }
        b.ev("Bars (0-4)", s[0]);
        if (s[1] != Integer.MAX_VALUE) b.ev("Strength", s[1] + " dBm");
        return b.saw("Your phone's own signal here is " + s[0] + " out of 4 bars" + (s[1] != Integer.MAX_VALUE ? " (" + s[1] + " dBm)" : "") + ".")
            .normal("This shows your own phone's signal only. It can't see other devices' radios.")
            .next("Use the live view in Room Sweep to compare spots. A sudden change in one corner is worth a closer look.").build();
    }

    /** {bars 0-4, dBm or MAX_VALUE}, or null when there's no reading. No permission needed on Android 9+. */
    public static int[] readSignal(Context c) {
        if (Build.VERSION.SDK_INT < 28) return null;
        try {
            TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            SignalStrength ss = tm == null ? null : tm.getSignalStrength();
            if (ss == null) return null;
            int dbm = Integer.MAX_VALUE;
            if (Build.VERSION.SDK_INT >= 29) {
                for (CellSignalStrength cs : ss.getCellSignalStrengths()) {
                    int d = cs.getDbm();
                    if (d != Integer.MAX_VALUE && d < 0 && (dbm == Integer.MAX_VALUE || d > dbm)) dbm = d;
                }
                if (ss.getCellSignalStrengths().isEmpty()) return null;
            }
            return new int[]{ss.getLevel(), dbm};
        } catch (Exception e) {
            return null;
        }
    }
}
