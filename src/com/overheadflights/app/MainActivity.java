package com.overheadflights.app;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_PERMISSIONS = 101;

    private Switch switchContinuous;
    private TextView txtModeDesc;
    private TextView txtStatus;
    private TextView txtLocation;
    private TextView txtListHeader;
    private LinearLayout aircraftContainer;
    private Button btnScanNow;

    private final FlightScanner scanner = new FlightScanner();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LocationManager locationManager;
    private boolean receiverRegistered = false;

    private final LocationListener gpsListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            txtLocation.setText(String.format(
                    Locale.US,
                    "Location: %.5f, %.5f (Accuracy: %.0fm)",
                    location.getLatitude(), location.getLongitude(), location.getAccuracy()));
        }

        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {}

        @Override
        public void onProviderEnabled(String provider) {}

        @Override
        public void onProviderDisabled(String provider) {}
    };

    private final BroadcastReceiver scanReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (FlightMonitorService.ACTION_SERVICE_STOPPED.equals(intent.getAction())) {
                switchContinuous.setChecked(false);
                updateModeUi(false);
                return;
            }

            if (FlightMonitorService.ACTION_SCAN_UPDATE.equals(intent.getAction())) {
                String error = intent.getStringExtra(FlightMonitorService.EXTRA_ERROR);
                if (error != null) {
                    txtStatus.setText("Scan error: " + error);
                    return;
                }
                double lat = intent.getDoubleExtra(FlightMonitorService.EXTRA_LAT, 0.0);
                double lon = intent.getDoubleExtra(FlightMonitorService.EXTRA_LON, 0.0);
                @SuppressWarnings("unchecked")
                ArrayList<AircraftInfo> list =
                        (ArrayList<AircraftInfo>) intent.getSerializableExtra(FlightMonitorService.EXTRA_AIRCRAFT_LIST);
                if (list != null) {
                    renderScanResult(lat, lon, list);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        NotificationHelper.ensureChannels(this);

        switchContinuous = findViewById(R.id.switch_continuous);
        txtModeDesc = findViewById(R.id.mode_description);
        txtStatus = findViewById(R.id.txt_status);
        txtLocation = findViewById(R.id.txt_location);
        txtListHeader = findViewById(R.id.txt_list_header);
        aircraftContainer = findViewById(R.id.aircraft_container);
        btnScanNow = findViewById(R.id.btn_scan_now);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);

        SharedPreferences prefs = getSharedPreferences(FlightMonitorService.PREFS_NAME, MODE_PRIVATE);
        boolean isContinuous = prefs.getBoolean(FlightMonitorService.KEY_CONTINUOUS_MODE, false);
        switchContinuous.setChecked(isContinuous);
        updateModeUi(isContinuous);

        switchContinuous.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!buttonView.isPressed()) {
                    return;
                }
                prefs.edit().putBoolean(FlightMonitorService.KEY_CONTINUOUS_MODE, isChecked).apply();
                updateModeUi(isChecked);
                if (isChecked) {
                    if (hasLocationPermission()) {
                        startContinuousService();
                    } else {
                        requestRequiredPermissions();
                    }
                } else {
                    stopContinuousService();
                }
            }
        });

        btnScanNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (hasLocationPermission()) {
                    triggerSingleScan();
                } else {
                    requestRequiredPermissions();
                }
            }
        });

        if (hasLocationPermission()) {
            onPermissionsReady(isContinuous);
        } else {
            requestRequiredPermissions();
        }
    }

    private void onPermissionsReady(boolean isContinuous) {
        startLocationUpdates();
        if (isContinuous) {
            startContinuousService();
        } else {
            triggerSingleScan();
        }
    }

    private void updateModeUi(boolean isContinuous) {
        txtModeDesc.setText(isContinuous
                ? getString(R.string.mode_continuous_desc)
                : getString(R.string.mode_on_open_desc));
    }

    private void startContinuousService() {
        Intent intent = new Intent(this, FlightMonitorService.class);
        intent.setAction(FlightMonitorService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        txtStatus.setText("Continuous background radar started...");
    }

    private void stopContinuousService() {
        Intent intent = new Intent(this, FlightMonitorService.class);
        intent.setAction(FlightMonitorService.ACTION_STOP);
        startService(intent);
        txtStatus.setText("Switched to Scan on Open mode.");
    }

    private void triggerSingleScan() {
        btnScanNow.setEnabled(false);
        txtStatus.setText("Scanning 5 km airspace...");

        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final FlightScanner.ScanResult res = scanner.scanOnce(MainActivity.this);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnScanNow.setEnabled(true);
                            renderScanResult(res.lat, res.lon, res.aircraft);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            btnScanNow.setEnabled(true);
                            txtStatus.setText("Scan failed: " + e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void renderScanResult(double lat, double lon, List<AircraftInfo> list) {
        String timeStr = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        txtStatus.setText(String.format(
                Locale.US,
                "Last scan at %s — %d airborne within 5 km",
                timeStr, list.size()));
        txtLocation.setText(String.format(Locale.US, "Location: %.5f, %.5f", lat, lon));
        txtListHeader.setText(String.format(Locale.US, "Nearby Airborne Objects (%d)", list.size()));

        aircraftContainer.removeAllViews();
        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(getString(R.string.empty_airspace));
            empty.setTextColor(Color.parseColor("#5C6B7A"));
            empty.setPadding(8, 24, 8, 24);
            aircraftContainer.addView(empty);
            return;
        }

        for (AircraftInfo ac : list) {
            aircraftContainer.addView(buildAircraftCard(ac));
        }
    }

    private View buildAircraftCard(AircraftInfo ac) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(Color.WHITE);
        card.setPadding(28, 22, 28, 22);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 16);
        card.setLayoutParams(params);
        card.setElevation(2f);

        TextView title = new TextView(this);
        title.setText(ac.getVehicleKindLabel() + ": " + ac.getDisplayName()
                + (ac.airlineName.isEmpty() ? "" : " — " + ac.airlineName));
        title.setTextColor(ac.isHelicopter()
                ? Color.parseColor("#B71C1C")
                : Color.parseColor("#0D47A1"));
        title.setTextSize(16f);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);

        TextView route = new TextView(this);
        route.setText("Route: " + ac.getRouteSummary());
        route.setTextColor(Color.parseColor("#1A2332"));
        route.setTextSize(14f);
        route.setPadding(0, 6, 0, 4);
        card.addView(route);

        TextView telemetry = new TextView(this);
        telemetry.setText(ac.getTelemetrySummary());
        telemetry.setTextColor(Color.parseColor("#5C6B7A"));
        telemetry.setTextSize(12f);
        card.addView(telemetry);

        return card;
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestRequiredPermissions() {
        List<String> needed = new ArrayList<>();
        if (!hasLocationPermission()) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    private void startLocationUpdates() {
        if (!hasLocationPermission() || locationManager == null) {
            return;
        }
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER, 5000L, 10f, gpsListener);
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER, 5000L, 10f, gpsListener);
            }
        } catch (SecurityException ignored) {
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            if (hasLocationPermission()) {
                boolean isContinuous = getSharedPreferences(FlightMonitorService.PREFS_NAME, MODE_PRIVATE)
                        .getBoolean(FlightMonitorService.KEY_CONTINUOUS_MODE, false);
                onPermissionsReady(isContinuous);
            } else {
                Toast.makeText(this, "Location permission is required to scan 5 km radius", Toast.LENGTH_LONG).show();
                txtStatus.setText("Location permission denied.");
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(FlightMonitorService.ACTION_SCAN_UPDATE);
            filter.addAction(FlightMonitorService.ACTION_SERVICE_STOPPED);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(scanReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(scanReceiver, filter);
            }
            receiverRegistered = true;
        }
    }

    @Override
    protected void onStop() {
        if (receiverRegistered) {
            unregisterReceiver(scanReceiver);
            receiverRegistered = false;
        }
        if (locationManager != null) {
            locationManager.removeUpdates(gpsListener);
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
