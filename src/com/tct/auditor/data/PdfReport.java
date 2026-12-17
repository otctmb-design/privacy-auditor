package com.tct.auditor.data;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Writes a simple text PDF with Android's built-in PdfDocument (US Letter pages). */
public final class PdfReport {
    private PdfReport() {}

    private static final int W = 612, H = 792, M = 48;

    public static void write(List<String> lines, OutputStream os) throws IOException {
        PdfDocument doc = new PdfDocument();
        Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        body.setTextSize(10.5f);
        Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
        head.setTextSize(15f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        Paint bold = new Paint(Paint.ANTI_ALIAS_FLAG);
        bold.setTextSize(11.5f);
        bold.setTypeface(Typeface.DEFAULT_BOLD);

        int pageNo = 1;
        PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, pageNo).create());
        Canvas c = page.getCanvas();
        float y = M;
        for (String raw : lines) {
            Paint p = body;
            String text = raw;
            if (raw.startsWith("#")) { p = head; text = raw.substring(1); }
            else if (raw.startsWith("*")) { p = bold; text = raw.substring(1); }
            float lh = p.getTextSize() * 1.35f;
            List<String> wrapped = wrap(text, p, W - 2 * M);
            if (wrapped.isEmpty()) wrapped.add("");
            for (String w : wrapped) {
                if (y + lh > H - M) {
                    doc.finishPage(page);
                    pageNo++;
                    page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, pageNo).create());
                    c = page.getCanvas();
                    y = M;
                }
                y += lh;
                c.drawText(w, M, y, p);
            }
        }
        doc.finishPage(page);
        try {
            doc.writeTo(os);
        } finally {
            doc.close();
        }
    }

    static List<String> wrap(String text, Paint p, float maxW) {
        List<String> out = new ArrayList<String>();
        if (text.isEmpty()) return out;
        String[] words = text.split(" ");
        StringBuilder line = new StringBuilder();
        for (String w : words) {
            String trial = line.length() == 0 ? w : line + " " + w;
            if (p.measureText(trial) <= maxW) {
                line.setLength(0);
                line.append(trial);
            } else {
                if (line.length() > 0) out.add(line.toString());
                // Very long single word: hard-break it.
                String rest = w;
                while (p.measureText(rest) > maxW && rest.length() > 1) {
                    int n = p.breakText(rest, true, maxW, null);
                    if (n <= 0) n = 1;
                    out.add(rest.substring(0, n));
                    rest = rest.substring(n);
                }
                line.setLength(0);
                line.append(rest);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }
}
