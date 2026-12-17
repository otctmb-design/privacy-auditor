package com.tct.auditor.scan;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.net.URL;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLHandshakeException;

/**
 * Check 16 on your tap only: opens one secure connection to a website you name and looks at who vouched
 * for it. Sends no data about you; it's the same as starting to open the page in a browser.
 */
public final class CertCheck {
    private CertCheck() {}

    public static AuditFinding check(String input) {
        String host = input.trim().toLowerCase(Locale.US);
        host = host.replaceFirst("^https?://", "");
        int slash = host.indexOf('/');
        if (slash >= 0) host = host.substring(0, slash);
        AuditFinding.Builder b = new AuditFinding.Builder("cert:" + host, 16, Utility.WIFI)
            .title("Website certificate: " + host).ev("Website", host);
        if (!host.matches("[a-z0-9.-]+\\.[a-z]{2,}(:[0-9]{1,5})?")) {
            return b.severity(Severity.INFO).saw("That doesn't look like a website address.")
                .normal("Type something like example.com.").next("Try again.").build();
        }
        HttpsURLConnection con = null;
        try {
            con = (HttpsURLConnection) new URL("https://" + host + "/").openConnection();
            con.setConnectTimeout(8000);
            con.setReadTimeout(8000);
            con.setInstanceFollowRedirects(false);
            con.setRequestMethod("HEAD");
            con.setRequestProperty("User-Agent", "PrivacyAuditor");
            con.connect();
            Certificate[] chain = con.getServerCertificates();
            X509Certificate leaf = (X509Certificate) chain[0];
            X509Certificate top = (X509Certificate) chain[chain.length - 1];
            boolean userCa = issuedByUserCa(top);
            String issuer = cn(leaf.getIssuerX500Principal().getName());
            String until = new SimpleDateFormat("d MMM yyyy", Locale.US).format(leaf.getNotAfter());
            b.ev("Vouched for by", issuer).ev("Valid until", until).ev("Chain length", chain.length)
                .ev("Connection", con.getCipherSuite());
            if (userCa) {
                return b.severity(Severity.WARN).confidence(Confidence.CONFIRMED)
                    .saw("The secure connection to " + host + " was vouched for by a certificate someone added to this phone, not a public one.")
                    .normal("Only normal on work or school phones. Otherwise someone may be reading your secure traffic.")
                    .next("Don't sign in to anything. Check Settings > Security > User credentials, and try mobile data instead.")
                    .build();
            }
            return b.severity(Severity.GOOD)
                .saw("The connection to " + host + " is properly secured. It's vouched for by " + issuer + ".")
                .normal("Yes. This is what a safe connection looks like.").next("Nothing to do.").build();
        } catch (SSLHandshakeException e) {
            return b.severity(Severity.WARN).ev("Error", e.getMessage())
                .saw("The phone refused the secure connection to " + host + ". Its certificate wasn't trusted.")
                .normal("Not normal for a well-known website. The network may be tampering with the connection.")
                .next("Don't sign in to anything on this network. Try again on mobile data.").build();
        } catch (Exception e) {
            return b.severity(Severity.INFO).ev("Error", e.getClass().getSimpleName() + ": " + e.getMessage())
                .saw("Couldn't reach " + host + " to check it.")
                .normal("The site may be down, or there's no internet right now.")
                .next("Check the address and your connection, then try again.").build();
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static boolean issuedByUserCa(X509Certificate top) {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidCAStore");
            ks.load(null, null);
            Set<String> userSubjects = new HashSet<String>();
            Enumeration<String> e = ks.aliases();
            while (e.hasMoreElements()) {
                String a = e.nextElement();
                if (!a.startsWith("user:")) continue;
                X509Certificate c = (X509Certificate) ks.getCertificate(a);
                if (c != null) userSubjects.add(c.getSubjectX500Principal().getName());
            }
            return userSubjects.contains(top.getIssuerX500Principal().getName())
                || userSubjects.contains(top.getSubjectX500Principal().getName());
        } catch (Exception e) {
            return false;
        }
    }

    private static String cn(String dn) {
        for (String part : dn.split(",")) {
            String t = part.trim();
            if (t.startsWith("O=")) return t.substring(2);
        }
        for (String part : dn.split(",")) {
            String t = part.trim();
            if (t.startsWith("CN=")) return t.substring(3);
        }
        return dn;
    }
}
