package com.tct.auditor.scan;

import java.util.ArrayList;
import java.util.List;

/**
 * Card type reader (capability 20). Sends exactly one command to a contactless card: "which payment
 * apps do you have?" (SELECT PPSE). It never asks for records, so it never sees the card number,
 * expiry date, name, PIN or security code, and it can't make a payment.
 */
public final class Emv {
    private Emv() {}

    /** SELECT by name "2PAY.SYS.DDF01". The only command this app ever sends to a card. */
    public static final byte[] SELECT_PPSE = {
        0x00, (byte) 0xA4, 0x04, 0x00, 0x0E,
        '2', 'P', 'A', 'Y', '.', 'S', 'Y', 'S', '.', 'D', 'D', 'F', '0', '1', 0x00
    };

    public static final class App {
        public String aid;
        public String label;
        public String scheme;
        public int priority;
    }

    /** True if the card said OK (status 90 00). */
    public static boolean ok(byte[] r) {
        return r != null && r.length >= 2 && (r[r.length - 2] & 0xFF) == 0x90 && r[r.length - 1] == 0;
    }

    /** Pulls the payment apps out of the card's answer. Only tags 4F (app id), 50 (label) and 87 (priority) are kept. */
    public static List<App> apps(byte[] r) {
        List<App> out = new ArrayList<App>();
        if (!ok(r)) return out;
        walk(r, 0, r.length - 2, out, null);
        return out;
    }

    private static void walk(byte[] b, int start, int end, List<App> out, App cur) {
        int i = start;
        try {
            while (i < end) {
                if (b[i] == 0 || b[i] == (byte) 0xFF) { i++; continue; }
                int tagStart = i;
                int tag = b[i++] & 0xFF;
                boolean constructed = (tag & 0x20) != 0;
                if ((tag & 0x1F) == 0x1F) {
                    do { tag = (tag << 8) | (b[i] & 0xFF); } while ((b[i++] & 0x80) != 0 && i < end);
                }
                int len = b[i++] & 0xFF;
                if (len == 0x81) { len = b[i++] & 0xFF; }
                else if (len == 0x82) { len = ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF); i += 2; }
                else if (len > 0x82) return;
                if (i + len > end || i <= tagStart) return;
                if (tag == 0x61) {
                    App a = new App();
                    walk(b, i, i + len, out, a);
                    if (a.aid != null) out.add(a);
                } else if (constructed) {
                    walk(b, i, i + len, out, cur);
                } else if (cur != null) {
                    if (tag == 0x4F) cur.aid = hex(b, i, len);
                    else if (tag == 0x50) cur.label = printable(b, i, len);
                    else if (tag == 0x87 && len > 0) cur.priority = b[i] & 0x0F;
                    if (cur.aid != null) cur.scheme = scheme(cur.aid);
                }
                i += len;
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            // A short or odd answer: keep what was read so far.
        }
    }

    static final String[][] SCHEMES = {
        {"A000000003", "Visa"}, {"A000000004", "Mastercard"}, {"A000000005", "Maestro (UK)"},
        {"A000000025", "American Express"}, {"A000000065", "JCB"}, {"A000000152", "Discover"},
        {"A000000324", "Discover"}, {"A000000333", "UnionPay"}, {"A000000277", "Interac"},
        {"A000000042", "CB (France)"}, {"A000000098", "Visa (US debit)"}, {"A000000384", "Eftpos (Australia)"},
        {"A000000620", "DNA (US debit)"}, {"A000000524", "RuPay"}, {"A000000658", "Mir"},
    };

    public static String scheme(String aid) {
        for (String[] s : SCHEMES) if (aid.startsWith(s[0])) return s[1];
        return "Other payment network";
    }

    static String hex(byte[] b, int off, int len) {
        StringBuilder s = new StringBuilder();
        for (int k = 0; k < len; k++) s.append(String.format("%02X", b[off + k] & 0xFF));
        return s.toString();
    }

    static String printable(byte[] b, int off, int len) {
        StringBuilder s = new StringBuilder();
        for (int k = 0; k < len; k++) {
            int c = b[off + k] & 0xFF;
            s.append(c >= 0x20 && c < 0x7F ? (char) c : ' ');
        }
        return s.toString().trim();
    }
}
