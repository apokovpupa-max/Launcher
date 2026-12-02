package com.carlauncher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;

/** Скорость и координаты (для спидометра и погоды). */
final class Loc implements LocationListener {
    static volatile double lat = Double.NaN, lon = Double.NaN;
    static volatile float kmh = -1;
    static volatile float bearing = -1;
    static volatile long speedAt = 0;
    private static Loc inst;

    static boolean granted(Context c) {
        return Build.VERSION.SDK_INT < 23
                || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("MissingPermission")
    static synchronized void start(Context c) {
        if (inst != null || !granted(c)) return;
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            Loc l = new Loc();
            for (String p : lm.getProviders(true)) {
                lm.requestLocationUpdates(p, 1000, 0, l, Looper.getMainLooper());
                Location last = lm.getLastKnownLocation(p);
                if (last != null && Double.isNaN(lat)) {
                    lat = last.getLatitude();
                    lon = last.getLongitude();
                }
            }
            inst = l;
        } catch (Exception e) {
            inst = null;
        }
    }

    static float currentKmh() {
        if (SystemClock.elapsedRealtime() - speedAt > 6000) return -1;
        return kmh;
    }

    @Override public void onLocationChanged(Location loc) {
        lat = loc.getLatitude();
        lon = loc.getLongitude();
        if (LocationManager.GPS_PROVIDER.equals(loc.getProvider()) && loc.hasSpeed()) {
            kmh = loc.getSpeed() * 3.6f;
            speedAt = SystemClock.elapsedRealtime();
            bearing = loc.hasBearing() && kmh > 3 ? loc.getBearing() : -1;
        }
    }

    @Override public void onStatusChanged(String p, int s, Bundle e) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }
}
