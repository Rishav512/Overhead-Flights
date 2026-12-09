package com.overheadflights.app;

import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class FlightMonitorService extends Service {

    public static final String ACTION_START = "com.overheadflights.app.ACTION_START";
    public static final String ACTION_STOP = "com.overheadflights.app.ACTION_STOP";
    public static final String ACTION_SCAN_UPDATE = "com.overheadflights.app.ACTION_SCAN_UPDATE";
    public static final String ACTION_SERVICE_STOPPED = "com.overheadflights.app.ACTION_SERVICE_STOPPED";

    public static final String EXTRA_AIRCRAFT_LIST = "aircraft_list";
    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LON = "lon";
    public static final String EXTRA_ERROR = "error";

    public static final String PREFS_NAME = "overhead_flights_prefs";
    public static final String KEY_CONTINUOUS_MODE = "continuous_mode";
    public static final String KEY_RADIUS_KM = "radius_km";

    private static final long POLL_INTERVAL_SECONDS = 20L;

    private ScheduledExecutorService scheduler;
    private final FlightScanner scanner = new FlightScanner();

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_CONTINUOUS_MODE, false)
                    .apply();
            Intent stopped = new Intent(ACTION_SERVICE_STOPPED);
            stopped.setPackage(getPackageName());
            sendBroadcast(stopped);
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        startForegroundCompat("Scanning 5 km radius every 20s...");
        startPolling();
        return START_STICKY;
    }

    private void startForegroundCompat(String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                    NotificationHelper.SERVICE_NOTIFICATION_ID,
                    NotificationHelper.buildServiceNotification(this, text),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(
                    NotificationHelper.SERVICE_NOTIFICATION_ID,
                    NotificationHelper.buildServiceNotification(this, text));
        }
    }

    private void startPolling() {
        if (scheduler != null && !scheduler.isShutdown()) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleAtFixedRate(new Runnable() {
            @Override
            public void run() {
                runScanCycle();
            }
        }, 0, POLL_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void runScanCycle() {
        Intent update = new Intent(ACTION_SCAN_UPDATE);
        update.setPackage(getPackageName());
        try {
            double radiusKm = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .getFloat(KEY_RADIUS_KM, (float) FlightScanner.DEFAULT_RADIUS_KM);
            FlightScanner.ScanResult res = scanner.scanOnce(this, radiusKm);
            update.putExtra(EXTRA_AIRCRAFT_LIST, new ArrayList<>(res.aircraft));
            update.putExtra(EXTRA_LAT, res.lat);
            update.putExtra(EXTRA_LON, res.lon);

            String status = String.format(
                    Locale.US,
                    "%d airborne within %.0f km (%.4f, %.4f)",
                    res.aircraft.size(), radiusKm, res.lat, res.lon);
            updateServiceNotification(status);
        } catch (Exception e) {
            update.putExtra(EXTRA_ERROR, e.getMessage());
            updateServiceNotification("Scan paused: " + e.getMessage());
        }
        sendBroadcast(update);
    }

    private void updateServiceNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(
                    NotificationHelper.SERVICE_NOTIFICATION_ID,
                    NotificationHelper.buildServiceNotification(this, text));
        }
    }

    @Override
    public void onDestroy() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
