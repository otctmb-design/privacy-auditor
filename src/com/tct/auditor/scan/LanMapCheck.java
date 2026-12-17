package com.tct.auditor.scan;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import com.tct.auditor.core.AuditFinding;
import com.tct.auditor.core.Confidence;
import com.tct.auditor.core.Gate;
import com.tct.auditor.core.Severity;
import com.tct.auditor.core.Utility;

import java.util.ArrayList;
import java.util.List;

/** Home Network Map, part 1 (capabilities 11-13): who's on your network and what they announce. */
public final class LanMapCheck implements CheckSource, Authorizable, Fixable {
    private static final Utility U = Utility.LAN;
    static final int MAX_LISTED = 40;

    @Override public String name() { return "Devices on your network"; }
    @Override public Utility utility() { return U; }
    @Override public boolean inFullAudit() { return true; }

    @Override
    public Gate gate(Context c) {
        return lanGate(c);
    }

    static Gate lanGate(Context c) {
        Lan.Net n = Lan.current(c);
        if (n == null) {
            return Gate.turnedOff("The phone isn't on a home or office Wi-Fi right now (or it's on mobile data), so "
                + "there's no local network to map.");
        }
        if (!Lan.authorized(c, n)) {
            return Gate.needsAuthorization("Before anything is checked on " + n.label() + ", confirm it's your network "
                + "or one you have permission to test.");
        }
        return Gate.READY;
    }

    @Override
    public String reminder(Context c) {
        Lan.Net n = Lan.current(c);
        return (n == null ? "" : "Network: " + n.label() + "\n\n") + Lan.REMINDER;
    }

    @Override
    public void authorize(Context c, boolean yes) {
        Lan.authorize(c, Lan.current(c), yes);
    }

    @Override public String fixLabel() { return "Open Wi-Fi settings"; }
    @Override public Intent fixIntent(Context c) { return new Intent(Settings.ACTION_WIFI_SETTINGS); }

    @Override
    public List<AuditFinding> run(Context c, Progress p) throws Exception {
        Lan.Net n = Lan.current(c);
        LanDiscovery.Result r = LanDiscovery.run(c, n, p);
        return findings(n, r);
    }

    static List<AuditFinding> findings(Lan.Net n, LanDiscovery.Result r) {
        List<AuditFinding> out = new ArrayList<AuditFinding>();
        int unnamed = 0;
        List<String> lines = new ArrayList<String>();
        for (LanDiscovery.Device d : r.devices.values()) {
            if (!d.named()) unnamed++;
            if (lines.size() < MAX_LISTED) lines.add(d.ip + "  " + d.name());
        }
        int total = r.devices.size();
        AuditFinding.Builder sum = new AuditFinding.Builder("lan:summary", 11, U).confidence(Confidence.HEURISTIC)
            .title("Devices on " + n.label())
            .ev("Devices found", total).ev("Could be named", total - unnamed)
            .ev("Service announcements heard", r.mdnsReplies).ev("Smart-device replies", r.ssdpReplies)
            .ev("Your phone", n.myIp).ev("Router", n.gateway);
        StringBuilder list = new StringBuilder();
        for (String l : lines) list.append(l).append('\n');
        sum.ev("List", list.toString().trim());
        if (unnamed > 0) {
            sum.severity(Severity.CHECK)
                .saw(total + " devices answered on your network. " + unnamed + (unnamed == 1 ? " couldn't" : " couldn't")
                    + " be named.")
                .normal("Common. Many phones and smart plugs don't announce a name. It matters only if you can't account for one.")
                .next("Open your router's app or settings page and compare its device list. Remove anything you don't recognise "
                    + "and change the Wi-Fi password if you find a stranger.");
        } else {
            sum.severity(Severity.INFO).saw(total + " devices answered on your network, and every one could be named.")
                .normal("Good. Check that each one is yours.").next("Nothing to do unless something on the list surprises you.");
        }
        out.add(sum.build());

        int listed = 0;
        for (LanDiscovery.Device d : r.devices.values()) {
            if (listed++ >= MAX_LISTED) break;
            out.add(device(d));
        }

        List<String> upnp = new ArrayList<String>();
        boolean igd = false;
        for (LanDiscovery.Device d : r.devices.values()) {
            if (d.services.contains("_ssdp")) upnp.add(d.name());
            if (d.upnpGateway && (d.router || d.ip.equals(n.gateway))) igd = true;
        }
        AuditFinding.Builder ub = new AuditFinding.Builder("lan:upnp", 12, U).confidence(Confidence.CONFIRMED)
            .title("Router's automatic door-opening (UPnP)").ev("Smart devices that replied", upnp.size());
        if (!upnp.isEmpty()) ub.ev("Names", DevicePostureCheck.join(upnp));
        if (igd) {
            out.add(ub.severity(Severity.CHECK)
                .saw("Your router lets apps and gadgets on your network open doors to the internet by themselves (UPnP).")
                .normal("Common and handy for games and video calls, but a hacked gadget can use it to let outsiders in.")
                .next("If you don't game or host anything, switch off UPnP in your router's settings. Turn it back on if "
                    + "something stops working.").build());
        } else {
            out.add(ub.severity(Severity.GOOD).saw("Your router didn't offer automatic door-opening (UPnP) when asked.")
                .normal("Good. It's either off or not offered to this phone.").next("Nothing to do.").build());
        }
        return out;
    }

    private static AuditFinding device(LanDiscovery.Device d) {
        AuditFinding.Builder b = new AuditFinding.Builder("lan:device:" + d.key(), 11, U).severity(Severity.INFO)
            .confidence(Confidence.HEURISTIC).title(d.name()).ev("Address", d.ip);
        if (d.maker != null) b.ev("Maker (best guess)", d.maker);
        if (d.model != null) b.ev("Model", d.model);
        if (d.hostname != null) b.ev("Network name", d.hostname);
        String type = d.typeGuess();
        if (type != null) b.ev("Probably a", type);
        List<String> offers = new ArrayList<String>();
        for (String s : d.services) if (!s.equals("_ssdp")) offers.add(Mdns.plain(s));
        if (d.services.contains("_ssdp")) offers.add("smart-device control (UPnP)");
        if (!offers.isEmpty()) b.ev("Offers", DevicePostureCheck.join(offers));
        for (String note : d.notes) b.ev("Note", note);
        b.ev("Answered hello", d.answeredPing ? "yes" : "no (found from its announcements)");
        String what = d.router ? "This is the router that connects your home to the internet."
            : "Found at " + d.ip + (type != null ? ", probably a " + type : "") + (d.maker != null ? " made by " + d.maker : "") + ".";
        return b.saw(what).normal(d.named() ? "Looks like an ordinary home device." : "It didn't say what it is. Many gadgets don't.")
            .next(d.named() ? "Nothing to do if it's yours." : "Find it in your router's device list. If nobody in your home owns it, "
                + "block it there and change your Wi-Fi password.").build();
    }
}
