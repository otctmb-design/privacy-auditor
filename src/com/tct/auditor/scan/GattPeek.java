package com.tct.auditor.scan;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Capability 5: lists the services a gadget offers, only when you tap the button. It connects briefly, asks for
 * the list, and disconnects. It never reads values, never writes, never pairs.
 */
public final class GattPeek {
    private GattPeek() {}

    /** Runs on a background thread. Returns plain-English lines, or one line explaining why it couldn't. */
    public static List<String> services(Context c, String address) {
        final List<String> out = new ArrayList<String>();
        BluetoothAdapter a = Ble.adapter(c);
        if (a == null || !a.isEnabled()) {
            out.add("Bluetooth is off.");
            return out;
        }
        BluetoothDevice d;
        try {
            d = a.getRemoteDevice(address);
        } catch (Exception e) {
            out.add("This gadget's address isn't usable.");
            return out;
        }
        final CountDownLatch done = new CountDownLatch(1);
        final boolean[] ok = {false};
        BluetoothGattCallback cb = new BluetoothGattCallback() {
            @Override
            public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
                try {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        if (!g.discoverServices()) done.countDown();
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        done.countDown();
                    }
                } catch (SecurityException e) {
                    done.countDown();
                }
            }

            @Override
            public void onServicesDiscovered(BluetoothGatt g, int status) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    synchronized (out) {
                        for (BluetoothGattService s : g.getServices()) {
                            out.add(Ble.serviceName(s.getUuid()) + "  (" + s.getUuid().toString().substring(0, 8) + ")");
                        }
                    }
                    ok[0] = true;
                }
                done.countDown();
            }
        };
        BluetoothGatt g = null;
        try {
            g = d.connectGatt(c, false, cb, BluetoothDevice.TRANSPORT_LE);
            boolean finished = done.await(15, TimeUnit.SECONDS);
            synchronized (out) {
                if (!ok[0]) {
                    out.clear();
                    out.add(finished ? "The gadget didn't accept a connection. Many trackers only talk to their owner's phone."
                        : "No answer within 15 seconds. It may have moved away or changed its radio address.");
                } else if (out.isEmpty()) {
                    out.add("It accepted the connection but listed no services.");
                }
            }
        } catch (SecurityException e) {
            out.clear();
            out.add("Android needs your OK for \"Nearby devices\" before the app can ask a gadget for its services.");
        } catch (InterruptedException e) {
            out.add("Stopped.");
        } finally {
            if (g != null) {
                try {
                    g.disconnect();
                    g.close();
                } catch (SecurityException ignored) { }
            }
        }
        return out;
    }
}
