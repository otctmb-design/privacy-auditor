package com.tct.auditor.scan;

/** Small in-place FFT for the live sound view. Sound is analysed and thrown away, never stored. */
public final class Fft {
    private Fft() {}

    /** Turns n samples (n a power of two) into n/2 levels in decibels, with a Hann window. */
    public static float[] levels(short[] samples, int n) {
        double[] re = new double[n];
        double[] im = new double[n];
        for (int i = 0; i < n; i++) {
            double w = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (n - 1));
            re[i] = samples[i] / 32768.0 * w;
        }
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = i + k + len / 2;
                    double xr = re[b] * cr - im[b] * ci;
                    double xi = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi;
                    re[a] += xr; im[a] += xi;
                    double nr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = nr;
                }
            }
        }
        float[] out = new float[n / 2];
        for (int i = 0; i < n / 2; i++) {
            double mag = Math.sqrt(re[i] * re[i] + im[i] * im[i]) / (n / 4.0);
            out[i] = (float) (20 * Math.log10(mag + 1e-9));
        }
        return out;
    }

    /** Loudest level in a frequency range, in dB. */
    public static float peak(float[] lv, int rate, int n, int fromHz, int toHz) {
        int a = Math.max(1, fromHz * n / rate), b = Math.min(lv.length - 1, toHz * n / rate);
        float m = -200;
        for (int i = a; i <= b; i++) m = Math.max(m, lv[i]);
        return m;
    }

    /** Middle level in a range, a rough "background noise" figure. */
    public static float median(float[] lv, int rate, int n, int fromHz, int toHz) {
        int a = Math.max(1, fromHz * n / rate), b = Math.min(lv.length - 1, toHz * n / rate);
        float[] c = new float[b - a + 1];
        System.arraycopy(lv, a, c, 0, c.length);
        java.util.Arrays.sort(c);
        return c[c.length / 2];
    }

    /** Frequency of the loudest bin in a range. */
    public static int peakHz(float[] lv, int rate, int n, int fromHz, int toHz) {
        int a = Math.max(1, fromHz * n / rate), b = Math.min(lv.length - 1, toHz * n / rate), best = a;
        for (int i = a; i <= b; i++) if (lv[i] > lv[best]) best = i;
        return best * rate / n;
    }
}
