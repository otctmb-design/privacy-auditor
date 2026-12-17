package com.tct.auditor.scan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Registry of real checks in this build. Each phase adds its sources here. */
public final class Checks {
    private Checks() {}

    public static List<CheckSource> all() {
        List<CheckSource> l = new ArrayList<CheckSource>();
        // Phase 2: Phone and App Check
        l.add(new DevicePostureCheck());
        l.add(new AppReviewCheck());
        l.add(new PairedDevicesCheck());
        // Phase 2: Is This Wi-Fi Safe?
        l.add(new NetworkSnapshotCheck());
        l.add(new NearbyWifiCheck());
        l.add(new DataUseCheck());
        // Phase 3: Tracker Radar
        l.add(new BleRadarCheck());
        l.add(new LanMapCheck());
        l.add(new OpenDoorCheck());
        l.add(new NfcCheck());
        l.add(new SweepCheck());
        return Collections.unmodifiableList(l);
    }
}
