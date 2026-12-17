package com.tct.auditor.scan;

import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.Tag;
import android.nfc.tech.IsoDep;
import android.nfc.tech.MifareClassic;
import android.nfc.tech.MifareUltralight;
import android.nfc.tech.Ndef;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * NFC tag reader (capability 19) and card type reader (capability 20). Real Android NFC APIs.
 * Reads only what a tag offers to everyone. Never writes, never unlocks, never opens a link.
 */
public final class TagReader {
    private TagReader() {}

    private static final Utility U = Utility.TAGS;

    public static List<AuditFinding> read(Tag tag) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        List<String> techs = new ArrayList<String>();
        for (String t : tag.getTechList()) techs.add(t.substring(t.lastIndexOf('.') + 1));

        IsoDep iso = IsoDep.get(tag);
        if (iso != null && Ndef.get(tag) == null) {
            out.addAll(card(iso));
            return out;
        }

        String id = Emv.hex(tag.getId(), 0, tag.getId().length);
        AuditFinding.Builder sum = new AuditFinding.Builder("tag:" + id, 19, U).confidence(Confidence.CONFIRMED)
            .severity(Severity.INFO).ev("Tag ID", id.isEmpty() ? "none" : id).ev("Kinds it speaks", DevicePostureCheck.join(techs));
        String chip = chip(tag);
        if (chip != null) sum.ev("Chip", chip);

        Ndef ndef = Ndef.get(tag);
        if (ndef == null) {
            out.add(sum.title("Tag with no readable message")
                .saw("This tag holds no message your phone can read" + (chip != null ? " (" + chip + ")" : "") + ".")
                .normal("Normal for key fobs, hotel keys and transit cards. Their contents are locked.")
                .next("Nothing to do.").build());
            return out;
        }
        NdefMessage msg = ndef.getCachedNdefMessage();
        NdefRecord[] recs = msg == null ? new NdefRecord[0] : msg.getRecords();
        int used = msg == null ? 0 : msg.getByteArrayLength();
        sum.ev("Tag type", ndef.getType().replace("org.nfcforum.ndef.", "NFC Forum "))
            .ev("Memory used", used + " of " + ndef.getMaxSize() + " bytes")
            .ev("Can be rewritten", ndef.isWritable() ? "yes" : "no, it's locked")
            .ev("Records", recs.length);

        boolean hasAction = false;
        int n = 0;
        for (NdefRecord r : recs) {
            if (++n > 10) break;
            AuditFinding f = record(id, n, r);
            if (f.severity != Severity.INFO) hasAction = true;
            out.add(f);
        }
        if (ndef.isWritable() && recs.length > 0) {
            sum.severity(Severity.CHECK).title("Tag that anyone can rewrite")
                .saw("This tag holds " + recs.length + (recs.length == 1 ? " item" : " items") + " and isn't locked.")
                .normal("Fine for your own tags. On a public poster or sticker it means anyone could have swapped what's on it.")
                .next("If it's your tag, lock it with an NFC writing app once it's set up. If it's public, check the link below before you open it.");
        } else if (recs.length == 0) {
            sum.title("Empty tag").saw("This tag is empty" + (ndef.isWritable() ? " and can be written to." : "."))
                .normal("Normal for a new sticker.").next("Nothing to do.");
        } else {
            sum.title("Locked tag").saw("This tag holds " + recs.length + (recs.length == 1 ? " item" : " items") + " and is locked.")
                .normal("Good. Nobody can change what's on it.")
                .next(hasAction ? "Read the item below before you use it." : "Nothing to do.");
        }
        out.add(0, sum.build());
        return out;
    }

    private static String chip(Tag tag) {
        MifareUltralight ul = MifareUltralight.get(tag);
        if (ul != null) return ul.getType() == MifareUltralight.TYPE_ULTRALIGHT_C ? "MIFARE Ultralight C" : "MIFARE Ultralight or NTAG";
        MifareClassic mc = MifareClassic.get(tag);
        if (mc != null) return "MIFARE Classic, " + mc.getSize() + " bytes, " + mc.getSectorCount() + " sectors (contents locked; not read)";
        return null;
    }

    static AuditFinding record(String id, int n, NdefRecord r) {
        AuditFinding.Builder b = new AuditFinding.Builder("tag:" + id + ":" + n, 19, U).confidence(Confidence.CONFIRMED)
            .severity(Severity.INFO).ev("Record type", tnf(r.getTnf()) + " " + new String(r.getType(), Charset.forName("US-ASCII")))
            .ev("Size", r.getPayload().length + " bytes");
        String mime = r.getTnf() == NdefRecord.TNF_MIME_MEDIA ? new String(r.getType(), Charset.forName("US-ASCII")).toLowerCase(Locale.US) : null;
        Uri u = null;
        try { u = r.toUri(); } catch (Exception ignored) { }
        if (u != null) {
            String link = u.toString();
            b.ev("Link", link);
            String[] risk = linkRisk(u);
            int level = Integer.parseInt(risk[0]);
            b.title("Link on the tag").confidence(Confidence.HEURISTIC)
                .severity(level == 2 ? Severity.WARN : level == 1 ? Severity.CHECK : Severity.INFO)
                .saw("The tag points to " + link + ". The app didn't open it.")
                .normal(risk[1]).next(risk[2]);
            return b.build();
        }
        if (r.getTnf() == NdefRecord.TNF_WELL_KNOWN && Arrays.equals(r.getType(), NdefRecord.RTD_TEXT)) {
            String text = text(r.getPayload());
            b.ev("Text", text);
            return b.title("Text on the tag").saw("The tag says: \"" + clip(text, 120) + "\"")
                .normal("Plain text can't do anything by itself.").next("Nothing to do.").build();
        }
        if ("application/vnd.wfa.wsc".equals(mime)) {
            return b.title("Wi-Fi joining card").severity(Severity.CHECK)
                .saw("This tag tries to make your phone join a Wi-Fi network. The app didn't join it.")
                .normal("Common for guest Wi-Fi at home or in shops. A tag like this on a random poster could lead you to a fake hotspot.")
                .next("Only accept if you know who put it there. Then run Is This Wi-Fi Safe? once you're connected.").build();
        }
        if (r.getTnf() == NdefRecord.TNF_EXTERNAL_TYPE && "android.com:pkg".equals(new String(r.getType(), Charset.forName("US-ASCII")))) {
            String pkg = new String(r.getPayload(), Charset.forName("US-ASCII"));
            b.ev("App", pkg);
            return b.title("App opener").severity(Severity.CHECK)
                .saw("This tag asks your phone to open the app " + pkg + ", or the Play Store page for it.")
                .normal("Used by some products to open their app. It can't install anything by itself.")
                .next("Only install an app you were expecting, and only from the Play Store.").build();
        }
        if ("text/vcard".equals(mime) || "text/x-vcard".equals(mime)) {
            return b.title("Contact card").saw("The tag holds a contact card (vCard).")
                .normal("Normal for business-card tags.").next("Nothing to do unless you want to save the contact.").build();
        }
        if (r.getTnf() == NdefRecord.TNF_EMPTY) {
            return b.title("Empty record").saw("This part of the tag is empty.").normal("Normal.").next("Nothing to do.").build();
        }
        return b.title("Other data").saw("The tag holds data of type " + (mime != null ? mime : tnf(r.getTnf())) + ".")
            .normal("Usually app-specific data. Your phone won't act on it unless an app knows the type.")
            .next("Nothing to do unless you don't recognise the tag.").build();
    }

    static final String[] SHORTENERS = {"bit.ly", "tinyurl.com", "t.co", "goo.gl", "is.gd", "rb.gy", "cutt.ly", "ow.ly",
        "buff.ly", "tiny.cc", "shorturl.at", "rebrand.ly", "s.id", "v.gd"};

    /** Returns {level 0-2, is it normal, next step}. A pattern match, not proof. */
    public static String[] linkRisk(Uri u) {
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.US);
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.US);
        if (scheme.equals("tel") || scheme.equals("sms") || scheme.equals("smsto") || scheme.equals("mms")) {
            return new String[]{"1", "Tapping it would start a call or text. Some scams use paid numbers.",
                "Only call or text if you trust whoever put the tag there."};
        }
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return new String[]{"1", "This isn't an ordinary web link, so it may open an app or do something on your phone.",
                "Don't open it unless you know what it is."};
        }
        if (host.matches("[0-9.]+") || host.startsWith("[")) {
            return new String[]{"2", "The link uses a bare number address instead of a site name. Real businesses almost never do that.",
                "Don't open it."};
        }
        if (host.contains("xn--")) {
            return new String[]{"2", "The site name uses special letters that can look like a well-known site.",
                "Don't open it. Type the site's address yourself instead."};
        }
        for (String s : SHORTENERS) {
            if (host.equals(s) || host.endsWith("." + s)) {
                return new String[]{"1", "It's a shortened link, so you can't see where it really goes.",
                    "Only open it if you trust the poster or sticker. You can paste it into a link-preview site first."};
            }
        }
        if (scheme.equals("http")) {
            return new String[]{"1", "The link isn't secure (http, not https), so anyone on the same Wi-Fi could see or change the page.",
                "Fine for a quick look. Don't type passwords or card details on that page."};
        }
        return new String[]{"0", "An ordinary secure web link to " + host + ".", "Check the site name is the one you expect before you open it."};
    }

    static String text(byte[] p) {
        if (p.length == 0) return "";
        int lang = p[0] & 0x3F;
        String cs = (p[0] & 0x80) != 0 ? "UTF-16" : "UTF-8";
        if (1 + lang > p.length) return "";
        return new String(p, 1 + lang, p.length - 1 - lang, Charset.forName(cs));
    }

    static String tnf(short t) {
        switch (t) {
            case NdefRecord.TNF_WELL_KNOWN: return "Standard";
            case NdefRecord.TNF_MIME_MEDIA: return "Media";
            case NdefRecord.TNF_ABSOLUTE_URI: return "Address";
            case NdefRecord.TNF_EXTERNAL_TYPE: return "App-specific";
            case NdefRecord.TNF_EMPTY: return "Empty";
            default: return "Unknown";
        }
    }

    static String clip(String s, int n) {
        return s.length() > n ? s.substring(0, n) + "..." : s;
    }

    /** Asks a contactless card which payment apps it has. Nothing else is sent. */
    static List<AuditFinding> card(IsoDep iso) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        AuditFinding.Builder b = new AuditFinding.Builder("card", 20, U).confidence(Confidence.CONFIRMED).severity(Severity.INFO)
            .ev("Asked", "Which payment apps do you have? (SELECT PPSE, one command)")
            .ev("Never asked", "card number, expiry, name, PIN, security code or payment");
        byte[] r = null;
        try {
            iso.connect();
            iso.setTimeout(2000);
            r = iso.transceive(Emv.SELECT_PPSE);
        } catch (Exception e) {
            b.ev("Card answer", "none (" + e.getClass().getSimpleName() + ")");
        } finally {
            try { iso.close(); } catch (Exception ignored) { }
        }
        List<Emv.App> apps = Emv.apps(r);
        if (apps.isEmpty()) {
            out.add(b.title("Card that isn't a payment card").ev("Answer status", r != null && r.length >= 2
                    ? Emv.hex(r, r.length - 2, 2) : "none")
                .saw("This card didn't list any payment apps.")
                .normal("Normal for ID badges, transit cards, passports and some phones.")
                .next("Nothing to do.").build());
            return out;
        }
        List<String> names = new ArrayList<String>();
        for (Emv.App a : apps) {
            names.add(a.scheme);
            b.ev("App " + a.aid, a.scheme + (a.label != null && !a.label.isEmpty() ? " (\"" + a.label + "\")" : "")
                + (a.priority > 0 ? ", priority " + a.priority : ""));
        }
        out.add(b.title("Contactless payment card")
            .saw("This card supports " + DevicePostureCheck.join(names) + ". The app didn't read the card number or anything else.")
            .normal("Normal. Every contactless card answers this question to any reader.")
            .next("Nothing to do. A sleeve or wallet with a metal layer stops other readers from asking.").build());
        return out;
    }
}
