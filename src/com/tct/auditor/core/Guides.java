package com.tct.auditor.core;

/** Built-in "What This Tool Does" cards for the Full Safe Audit and every tool. */
public final class Guides {
    private Guides() {}

    public static final UtilityGuide FULL_AUDIT = new UtilityGuide(
        "Full Safe Audit",
        "Runs every check that is safe to run without asking you anything extra, then shows what changed since "
            + "your trusted scan. Checks that need your OK (like looking at devices on a network) are skipped and listed.",
        new String[]{
            "Once a week as a routine safety check.",
            "After installing new apps or changing phone settings.",
            "When you arrive at a hotel, rental or new place.",
        },
        new String[]{
            "It doesn't scan other people's networks or devices.",
            "It can't see trackers that are switched off or out of range.",
            "It doesn't remove anything. It tells you what to look at.",
        },
        "Mixed. Each finding carries its own label: Confirmed, Pattern match or Sensor estimate.");

    public static UtilityGuide forUtility(Utility u) {
        switch (u) {
            case RADAR: return new UtilityGuide(u.title,
                "Listens for Bluetooth signals around you and points out trackers (like AirTags or Tiles) and gadgets "
                    + "that keep showing up wherever you go.",
                new String[]{
                    "You keep noticing the same unknown signal on walks or drives.",
                    "Before a trip, or after someone had access to your bag or car.",
                    "To check a room or car for Bluetooth gadgets.",
                },
                new String[]{
                    "It can't see a tracker that is switched off, has a dead battery, or is out of range.",
                    "Signal strength is a rough guess at distance, not a measurement.",
                    "Trackers change their radio address on purpose, so the app matches patterns, not addresses.",
                    "It doesn't use or save your GPS location.",
                    "Android hides some shop and location beacons from apps that promise not to track location, as this one does.",
                    "Follow-me mode uses a little extra battery and stops by itself after 8 hours.",
                },
                "Tracker type is a Pattern match. Distance and \"following you\" are Sensor estimates.");
            case WIFI: return new UtilityGuide(u.title,
                "Looks at the Wi-Fi you're on and the ones nearby, and tells you if anything looks unsafe: no password, "
                    + "old lock type, a look-alike hotspot, or traffic being redirected.",
                new String[]{
                    "Joining Wi-Fi at a hotel, cafe, airport or rental.",
                    "Your home Wi-Fi starts acting strangely.",
                    "Before doing banking or shopping on Wi-Fi.",
                },
                new String[]{
                    "It can't see inside other people's traffic, and doesn't try.",
                    "A look-alike hotspot warning is a pattern, not proof. Big venues often have many real hotspots.",
                    "Android limits Wi-Fi scans to 4 every 2 minutes, so results may be a little old.",
                    "Android only shows nearby Wi-Fi names to apps allowed to use Location. This app never reads or keeps where you are.",
                    "Data use per app needs Usage access, which you switch on in Android's settings.",
                },
                "Lock type and settings are Confirmed. Look-alike hotspot warnings are Pattern matches.");
            case LAN: return new UtilityGuide(u.title,
                "Lists the devices on your own home network (TVs, cameras, printers, smart plugs) and warns about ones "
                    + "that leave a door open, like an unprotected web page or remote-control port.",
                new String[]{
                    "After adding a new smart device at home.",
                    "When you see a device name you don't recognise.",
                    "Checking an Airbnb or rental network you have permission to test.",
                },
                new String[]{
                    "Only for networks you own or have permission to test. The app asks you to confirm first.",
                    "It knocks gently on a few common doors. It never tries passwords or breaks in.",
                    "Android hides some device details from apps, so some devices show as \"unknown\".",
                },
                "Open doors it reached are Confirmed. Device type and weak-spot matches are Pattern matches.");
            case TAGS: return new UtilityGuide(u.title,
                "Reads NFC stickers and tags (like smart posters, key fobs, business cards) and tells you what's on them, "
                    + "such as a web link, and whether they can be rewritten. It can also tell you what kind of contactless card you hold.",
                new String[]{
                    "Before tapping an unknown NFC sticker in public.",
                    "Checking whether your own tags are locked.",
                    "Seeing which payment apps a card supports.",
                },
                new String[]{
                    "It never reads card numbers, expiry dates, PINs or security codes.",
                    "It can't make or approve payments.",
                    "It only works when the tag touches the back of your phone.",
                },
                "Tag contents are Confirmed. Whether a link is risky is a Pattern match.");
            case PHONE: return new UtilityGuide(u.title,
                "Checks that your phone is up to date and locked down, and finds apps with powerful abilities, like "
                    + "reading your screen, drawing over other apps, or tracking your location.",
                new String[]{
                    "After installing an app from outside the Play Store.",
                    "If your phone has been out of your hands.",
                    "As part of a monthly check-up.",
                },
                new String[]{
                    "It doesn't remove apps or change settings. It shows you where to go.",
                    "Root checks look for signs only. A well-hidden root can slip past.",
                    "Android keeps the full history of camera and mic use in its own Privacy dashboard.",
                },
                "Settings and versions are Confirmed. Root signs and risky app mixes are Pattern matches.");
            case SWEEP: return new UtilityGuide(u.title,
                "Helps you look around a room: a magnet meter for hidden electronics, a camera helper to spot lens "
                    + "glints and infrared lights, and a monitor for odd phone signals and sounds.",
                new String[]{
                    "Arriving at a hotel room or rental.",
                    "Checking a changing room, office or car.",
                },
                new String[]{
                    "The magnet meter reacts to wiring, speakers and metal too. It can't prove a camera is there.",
                    "Many phone cameras block infrared light, so some IR lights won't show.",
                    "Sound is analysed live and never recorded or saved.",
                },
                "Everything in this tool is a Sensor estimate. Use it as a guide for where to look.");
            case HISTORY:
            default: return new UtilityGuide(u.title,
                "Keeps your past scans on this phone, shows what changed since your trusted scan, saves reports, and "
                    + "lets you try every tool with pretend data.",
                new String[]{
                    "After a scan, to see what's new or gone.",
                    "Saving a report to keep or share.",
                    "Trying the app before giving it any permissions.",
                },
                new String[]{
                    "Nothing is uploaded. If you uninstall the app, the history goes with it.",
                    "Pretend data is clearly marked and never mixed with real scans.",
                },
                "Comparisons are Confirmed against what was saved. Each finding keeps its own label.");
        }
    }

    /** Legal and authorized-use reminder (capability 31). */
    public static final String RULES =
        "Use this app only on your own phone, and on networks and devices you own or have permission to test.\n\n"
            + "The app only looks. It never breaks into anything, never tries passwords, and never uses root tricks.\n\n"
            + "It never reads card numbers, PINs or security codes.\n\n"
            + "It never collects or saves your GPS location, and it has no ads, analytics or cloud. "
            + "The only time it goes online is when you tap Check on \"Check a website's lock\". "
            + "Everything stays on this phone until you export it.";
}
