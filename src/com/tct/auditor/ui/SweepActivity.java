package com.tct.auditor.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.tct.auditor.scan.Fft;
import com.tct.auditor.scan.SweepCheck;

/**
 * Room Sweep live tools (capabilities 28-30): magnet meter, lens and infrared helper, live phone signal
 * and a live sound view. Everything is a sensor estimate. Sound is analysed in memory and never saved.
 */
public class SweepActivity extends Activity {
    private static final int RATE = 44100;
    private static final int N = 2048;

    private SensorManager sm;
    private Sensor mag;
    private float baseline = -1;
    private float lastField;
    private TextView magValue, magNote, sigValue, soundNote;
    private ProgressBar magBar;
    private SpectrumView spectrum;
    private Button soundBtn, torchBtn;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean listening;
    private Thread audioThread;
    private boolean torchOn;
    private String torchId;

    private final SensorEventListener magListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            float m = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
            lastField = lastField == 0 ? m : lastField * 0.8f + m * 0.2f;
            if (baseline < 0) baseline = lastField;
            float d = Math.abs(lastField - baseline);
            magValue.setText(Math.round(lastField) + " microtesla  (" + (d < 1 ? "normal" : "+" + Math.round(d) + " above normal") + ")");
            magBar.setProgress(Math.min(200, Math.round(d * 2)));
            magNote.setText(d > 30 ? "Strong. Something magnetic or electronic is very close. Look here."
                : d > 10 ? "Higher than normal. Keep moving slowly to find where it peaks."
                : "Nothing unusual right here.");
        }
        @Override public void onAccuracyChanged(Sensor s, int a) { }
    };

    private final Runnable signalTick = new Runnable() {
        @Override
        public void run() {
            int[] s = SweepCheck.readSignal(SweepActivity.this);
            sigValue.setText(s == null ? "No reading (needs Android 9+, and a SIM)."
                : s[0] + " of 4 bars" + (s[1] != Integer.MAX_VALUE ? "  (" + s[1] + " dBm)" : ""));
            main.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = Ui.screen(this);
        col.addView(Ui.h1(this, "Room sweep"));
        col.addView(Ui.sub(this, "These tools help you decide where to look. None of them can prove a camera or bug is there. "
            + "Nothing is saved, and sound is never recorded."));

        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        mag = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        LinearLayout m = Ui.card(this);
        m.addView(Ui.text(this, "Magnet meter", 16, Ui.TEXT, true));
        if (mag == null) {
            m.addView(Ui.sub(this, "This phone has no magnet sensor."));
            magValue = new TextView(this);
            magNote = new TextView(this);
            magBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        } else {
            m.addView(Ui.sub(this, "Hold the phone away from electronics and tap Set normal. Then move it slowly, a few "
                + "centimetres away, over smoke alarms, clocks, chargers, vents, lamps and picture frames. Speakers, "
                + "wiring and metal set it off too."));
            magValue = Ui.text(this, "Starting...", 20, Ui.TEXT, true);
            m.addView(magValue);
            magBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            magBar.setMax(200);
            m.addView(magBar);
            magNote = Ui.body(this, "");
            m.addView(magNote);
            m.addView(Ui.button(this, "Set normal here", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    baseline = lastField;
                }
            }));
        }
        col.addView(m);

        LinearLayout l = Ui.card(this);
        l.addView(Ui.text(this, "Lens finder", 16, Ui.TEXT, true));
        l.addView(Ui.body(this, Ui.bullets(new String[]{
            "Turn the room lights off and close the curtains.",
            "Turn on the flashlight below and hold the phone next to your eyes.",
            "Sweep the room slowly. A camera lens shines back as a tiny steady blue or purple dot.",
            "Move your head a little. A lens glint stays in one spot; glitter and glass sparkle and move.",
        })));
        torchId = SweepCheck.torchCamera(this);
        torchBtn = Ui.button(this, torchId == null ? "No flashlight on this phone" : "Flashlight on", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTorch(!torchOn);
            }
        });
        torchBtn.setEnabled(torchId != null);
        l.addView(torchBtn);
        l.addView(Ui.text(this, "Infrared lights", 15, Ui.TEXT, true));
        l.addView(Ui.sub(this, "Night-vision cameras use infrared lights you can't see. Many selfie cameras can. Open your "
            + "camera app, switch to the selfie camera, keep the room dark and point it at suspicious spots. Small "
            + "white or purple lights that you can't see with your eyes are worth a closer look. Test it first on a TV remote."));
        l.addView(Ui.button(this, "Open camera app", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTorch(false);
                ToolScreens.open(SweepActivity.this, new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
            }
        }));
        col.addView(l);

        LinearLayout s = Ui.card(this);
        s.addView(Ui.text(this, "Phone signal here", 16, Ui.TEXT, true));
        s.addView(Ui.sub(this, "Your own phone's signal, updated every 2 seconds. Walk around and compare spots. It can't "
            + "see other devices' radios. For Bluetooth gadgets, use Tracker Radar."));
        sigValue = Ui.text(this, "...", 18, Ui.TEXT, true);
        s.addView(sigValue);
        col.addView(s);

        LinearLayout a = Ui.card(this);
        a.addView(Ui.text(this, "Sound view", 16, Ui.TEXT, true));
        a.addView(Ui.sub(this, "Shows sound levels live, low pitches on the left and high on the right. The amber band is "
            + "too high for most adults to hear: some apps and ads use tones there to link your devices. Many phone mics "
            + "can't hear above 18 to 20 kHz, so silence there isn't proof. Uses the microphone only while you watch, "
            + "and nothing is recorded or saved."));
        spectrum = new SpectrumView(this);
        a.addView(spectrum, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 140)));
        soundNote = Ui.body(this, "Not listening.");
        a.addView(soundNote);
        soundBtn = Ui.button(this, "Start listening", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listening) stopAudio(); else startAudio();
            }
        });
        a.addView(soundBtn);
        col.addView(a);
    }

    private void setTorch(boolean on) {
        if (torchId == null) return;
        try {
            ((CameraManager) getSystemService(Context.CAMERA_SERVICE)).setTorchMode(torchId, on);
            torchOn = on;
            torchBtn.setText(on ? "Flashlight off" : "Flashlight on");
        } catch (Exception e) {
            if (on) Toast.makeText(this, "The flashlight is busy. Close the camera app and try again.", Toast.LENGTH_LONG).show();
        }
    }

    private void startAudio() {
        if (!Perms.has(this, Manifest.permission.RECORD_AUDIO)) {
            Perms.request(this, new String[]{Manifest.permission.RECORD_AUDIO});
            return;
        }
        final int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        final AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, N * 4));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException();
            rec.startRecording();
        } catch (Exception e) {
            soundNote.setText("The microphone is busy or unavailable.");
            return;
        }
        listening = true;
        soundBtn.setText("Stop listening");
        soundNote.setText("Listening...");
        audioThread = new Thread(new Runnable() {
            @Override
            public void run() {
                short[] buf = new short[N];
                boolean[] hits = new boolean[5];
                int frame = 0;
                while (listening) {
                    int got = 0;
                    while (got < N && listening) {
                        int r = rec.read(buf, got, N - got);
                        if (r <= 0) break;
                        got += r;
                    }
                    if (got < N) continue;
                    final float[] lv = Fft.levels(buf, N);
                    java.util.Arrays.fill(buf, (short) 0);
                    float noise = Fft.median(lv, RATE, N, 2000, 8000);
                    float hi = Fft.peak(lv, RATE, N, 17500, 20500);
                    hits[frame++ % 5] = hi - noise > 25 && hi > -80;
                    int count = 0;
                    for (boolean h : hits) if (h) count++;
                    final int hz = Fft.peakHz(lv, RATE, N, 17500, 20500);
                    final int loud = Fft.peakHz(lv, RATE, N, 50, 17000);
                    final boolean tone = count >= 3;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!listening) return;
                            spectrum.setLevels(lv, RATE);
                            soundNote.setText(tone
                                ? "Steady high-pitched tone at about " + String.format(java.util.Locale.US, "%.1f", hz / 1000f)
                                    + " kHz. Walk around: it gets stronger near the source. Check TVs, smart speakers and phones."
                                : "No hidden high-pitched tone heard. Loudest sound now: about " + loud + " Hz.");
                        }
                    });
                }
                try { rec.stop(); } catch (Exception ignored) { }
                rec.release();
            }
        }, "sound-view");
        audioThread.start();
    }

    private void stopAudio() {
        listening = false;
        soundBtn.setText("Start listening");
        soundNote.setText("Not listening. Nothing was recorded.");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (Perms.has(this, Manifest.permission.RECORD_AUDIO)) startAudio();
        else soundNote.setText("The sound view needs the microphone. Everything else on this screen still works.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mag != null) sm.registerListener(magListener, mag, SensorManager.SENSOR_DELAY_UI);
        main.post(signalTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mag != null) sm.unregisterListener(magListener);
        main.removeCallbacks(signalTick);
        if (listening) stopAudio();
        setTorch(false);
    }
}
