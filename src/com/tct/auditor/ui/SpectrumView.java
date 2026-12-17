package com.tct.auditor.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Draws the live sound levels as bars. The high-pitched band (17.5-20.5 kHz) is drawn in amber. */
public class SpectrumView extends View {
    private static final int BARS = 64;
    private final Paint low = new Paint();
    private final Paint high = new Paint();
    private final Paint text = new Paint();
    private float[] levels;
    private int rate = 44100;

    public SpectrumView(Context c) {
        super(c);
        low.setColor(Ui.ACCENT);
        high.setColor(0xFFFFB300);
        text.setColor(Ui.SUB);
        text.setTextSize(Ui.dp(c, 11));
        text.setAntiAlias(true);
    }

    public void setLevels(float[] lv, int sampleRate) {
        levels = lv;
        rate = sampleRate;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight() - Ui.dp(getContext(), 16);
        float bw = w / (float) BARS;
        if (levels != null) {
            int per = levels.length / BARS;
            for (int i = 0; i < BARS; i++) {
                float m = -200;
                for (int k = 0; k < per; k++) m = Math.max(m, levels[i * per + k]);
                float norm = Math.max(0, Math.min(1, (m + 100) / 90f));
                float hz = (i + 0.5f) * per * rate / (2f * levels.length);
                c.drawRect(i * bw + 1, h - norm * h, (i + 1) * bw - 1, h, hz >= 17500 && hz <= 20500 ? high : low);
            }
        }
        float y = getHeight() - Ui.dp(getContext(), 2);
        c.drawText("0", 0, y, text);
        c.drawText("10 kHz", w * 10000f / (rate / 2f) - Ui.dp(getContext(), 14), y, text);
        c.drawText("20 kHz", Math.min(w - Ui.dp(getContext(), 40), w * 20000f / (rate / 2f) - Ui.dp(getContext(), 14)), y, text);
    }
}
