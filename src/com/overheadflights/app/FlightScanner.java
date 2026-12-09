package com.overheadflights.app;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class FlightScanner {

    public static final double DEFAULT_RADIUS_KM = 5.0;
    private static final long NOTIFY_COOLDOWN_MS = 10 * 60 * 1000L;
    private static final Map<String, Long> NOTIFIED_HEX = new ConcurrentHashMap<>();

    public static class ScanResult {
        public final double lat;
        public final double lon;
        public final double radiusKm;
        public final List<AircraftInfo> aircraft;
        public final int newlyNotifiedCount;

        public ScanResult(double lat, double lon, double radiusKm, List<AircraftInfo> aircraft, int newlyNotifiedCount) {
            this.lat = lat;
            this.lon = lon;
            this.radiusKm = radiusKm;
            this.aircraft = aircraft;
            this.newlyNotifiedCount = newlyNotifiedCount;
        }
    }

    private final FlightRadarClient client = new FlightRadarClient();

    public ScanResult scanOnce(Context context, double radiusKm) throws Exception {
        Location loc = getBestLastLocation(context);
        if (loc == null) {
            throw new IllegalStateException("Location unavailable yet. Enable GPS and try again.");
        }

        List<AircraftInfo> nearby = client.fetchNearbyAirborne(
                loc.getLatitude(), loc.getLongitude(), radiusKm);

        long now = System.currentTimeMillis();
        int notified = 0;
        for (AircraftInfo ac : nearby) {
            String key = ac.hex.isEmpty() ? ac.getDisplayName() : ac.hex;
            Long lastNotified = NOTIFIED_HEX.get(key);
            if (lastNotified == null || (now - lastNotified) > NOTIFY_COOLDOWN_MS) {
                NotificationHelper.showAircraftAlert(context, ac);
                NOTIFIED_HEX.put(key, now);
                notified++;
            }
        }

        return new ScanResult(loc.getLatitude(), loc.getLongitude(), radiusKm, nearby, notified);
    }

    public static Location getBestLastLocation(Context context) {
        boolean hasFine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) {
            return null;
        }

        LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            return null;
        }

        Location best = null;
        for (String provider : lm.getProviders(true)) {
            try {
                Location candidate = lm.getLastKnownLocation(provider);
                if (candidate == null) {
                    continue;
                }
                if (best == null || candidate.getTime() > best.getTime()) {
                    best = candidate;
                }
            } catch (SecurityException ignored) {
            }
        }
        return best;
    }
}
