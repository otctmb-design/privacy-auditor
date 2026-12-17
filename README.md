<p align="center"><img src="icon.png" width="96" alt="Privacy Auditor icon"></p>

# Privacy Auditor

**Check your phone, your Wi-Fi and the room around you for privacy and safety problems.** Made by OTCT Design.

Privacy Auditor is a free Android app. One tap runs a full check and tells you, in plain words, what looks fine and what to fix. Results stay on your phone.

> Early version. Please report anything that looks wrong on the Issues tab.

## What it does

- **Phone and App Check:** update age, screen lock, signs of rooting, debugging left on, apps not from an app store, and which apps can use your camera, mic, location and texts.
- **Is This Wi-Fi Safe?:** your Wi-Fi's lock type, fake copies of your network nearby, VPN and DNS settings, and apps using unusual data.
- **Tracker Radar:** finds AirTags, Tiles, SmartTags and other trackers near you. Follow-me mode warns you if one keeps showing up.
- **Home Network Map:** lists the gadgets on your own Wi-Fi and gives a 0-100 risk score with a fix list. It asks you to confirm the network is yours first.
- **Tag and Card Reader:** reads NFC tags and stickers and flags risky links. It never writes to tags, never opens links, and never reads card numbers.
- **Room Sweep:** magnet meter, lens finder with the flashlight, and a sound view that flags odd high-pitched tones. Sound is never recorded.
- **Demo mode:** try every tool with pretend data.
- Save reports as PDF, web page or spreadsheet.

## Download

Download the latest APK from the **Releases** page (right side of this page).

Needs Android 8 or newer. Some tools need Bluetooth, NFC or a flashlight.

## Install on your Android phone

1. On your phone, open the Releases page and tap the `.apk` file to download it.
2. If the file ends in `.bin`, rename it so it ends in `.apk`.
3. Open your Downloads and tap the file.
4. If asked, tap **Settings** and turn on **Allow from this source**, then go back.
5. Tap **Install**. If Google Play Protect warns you, tap **More details**, then **Install anyway**.
6. Open **Privacy Auditor**.

To update later, install the new APK the same way. Your saved scans stay.

## Install with SideQuest (from a computer)

Use this if the steps above don't work on your phone.

1. Install **SideQuest** (the free desktop app) on your Windows, Mac or Linux computer.
2. On your phone, open **Settings > About phone** and tap **Build number** 7 times. This turns on Developer options.
3. Open **Settings > System > Developer options** and turn on **USB debugging**.
4. Plug your phone into the computer with a USB cable. On the phone, tap **Allow**.
5. In SideQuest, wait for the green dot (top left), then drag the `.apk` file onto the SideQuest window.
6. When it says done, open **Privacy Auditor** on your phone.
7. Turn USB debugging off again afterwards. (The app itself will flag it if you forget.)

> Google plans to make phones check who made an app before installing it (starting in some countries now, worldwide in 2027). If your phone blocks the install, the SideQuest way still works.

## Permissions and why

The app asks for each one only when you open the tool that needs it.

| Permission | Why |
|---|---|
| Location | Android requires it to see Wi-Fi names. Your location is never read or saved. |
| Nearby devices / Bluetooth | Tracker Radar and your paired gadgets list. |
| Wi-Fi and network | Wi-Fi safety check and Home Network Map. |
| Microphone | Room Sweep sound view. Nothing is recorded. |
| NFC | Tag and Card Reader. |
| See installed apps | Finds apps with risky access. |
| Usage access | Data use per app. You turn this on yourself. |
| Notifications | Follow-me mode, with a Stop button. |
| Internet | Only when you tap **Check** on "Check a website's lock". |

Only test networks you own or have permission to test.

## iPhone?

There's no iPhone version, and one isn't possible right now:

- iPhones only install apps from the App Store, or from TestFlight, which needs a paid Apple developer account ($99 a year).
- Free workarounds like AltStore need a computer and stop working every 7 days unless you refresh them.
- This is an Android app, so an iPhone version would be a full rewrite. Even then, iPhones don't let apps list your other apps, scan nearby Wi-Fi, see raw tracker signals or read most NFC cards, so most tools couldn't work.

## For developers

Plain Java, no libraries. Build with `build.sh` (tools listed at the top of the script). Changes are in `CHANGELOG.txt`.
