package com.overheadflights.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.AnimationSet;
import android.view.animation.TranslateAnimation;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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
    private TextView txtLiveBadge;
    private ProgressBar progressScan;
    private RadarView radarView;
    private LinearLayout aircraftContainer;
    private Button btnScanNow;
    private Button btnR5, btnR10, btnR25, btnR50;

    private double currentRadiusKm = FlightScanner.DEFAULT_RADIUS_KM;
    private final FlightScanner scanner = new FlightScanner();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LocationManager locationManager;
    private boolean receiverRegistered = false;

    private final LocationListener gpsListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            txtLocation.setText(String.format(
                    Locale.US,
                    "GPS: %.5f, %.5f (±%.0fm)",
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
        txtLiveBadge = findViewById(R.id.txt_live_badge);
        progressScan = findViewById(R.id.progress_scan);
        radarView = findViewById(R.id.radar_view);
        aircraftContainer = findViewById(R.id.aircraft_container);
        btnScanNow = findViewById(R.id.btn_scan_now);
        btnR5 = findViewById(R.id.btn_r5);
        btnR10 = findViewById(R.id.btn_r10);
        btnR25 = findViewById(R.id.btn_r25);
        btnR50 = findViewById(R.id.btn_r50);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);

        radarView.setOnAircraftTapListener(new RadarView.OnAircraftTapListener() {
            @Override
            public void onAircraftTapped(AircraftInfo aircraft) {
                showAircraftDetails(aircraft);
            }
        });

        SharedPreferences prefs = getSharedPreferences(FlightMonitorService.PREFS_NAME, MODE_PRIVATE);
        currentRadiusKm = prefs.getFloat(
                FlightMonitorService.KEY_RADIUS_KM, (float) FlightScanner.DEFAULT_RADIUS_KM);
        updateRadiusButtons();

        setupRadiusButton(btnR5, 5.0, prefs);
        setupRadiusButton(btnR10, 10.0, prefs);
        setupRadiusButton(btnR25, 25.0, prefs);
        setupRadiusButton(btnR50, 50.0, prefs);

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

    private void setupRadiusButton(Button btn, final double km, final SharedPreferences prefs) {
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                currentRadiusKm = km;
                prefs.edit().putFloat(FlightMonitorService.KEY_RADIUS_KM, (float) km).apply();
                updateRadiusButtons();
                if (hasLocationPermission()) {
                    triggerSingleScan();
                }
            }
        });
    }

    private void updateRadiusButtons() {
        styleRadiusButton(btnR5, Math.abs(currentRadiusKm - 5.0) < 0.1);
        styleRadiusButton(btnR10, Math.abs(currentRadiusKm - 10.0) < 0.1);
        styleRadiusButton(btnR25, Math.abs(currentRadiusKm - 25.0) < 0.1);
        styleRadiusButton(btnR50, Math.abs(currentRadiusKm - 50.0) < 0.1);
    }

    private void styleRadiusButton(Button btn, boolean selected) {
        btn.setBackgroundTintList(ColorStateList.valueOf(
                Color.parseColor(selected ? "#0284C7" : "#1E293B")));
        btn.setTextColor(Color.parseColor(selected ? "#FFFFFF" : "#94A3B8"));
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
        radarView.setSweeping(isContinuous);
        txtLiveBadge.setText(isContinuous ? "LIVE RADAR" : "ON OPEN");
        txtLiveBadge.setTextColor(Color.parseColor(isContinuous ? "#22C55E" : "#38BDF8"));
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
        progressScan.setVisibility(View.VISIBLE);
        radarView.setSweeping(true);
        txtLiveBadge.setText("SCANNING");
        txtLiveBadge.setTextColor(Color.parseColor("#38BDF8"));
        txtStatus.setText(String.format(Locale.US, "Scanning %.0f km airspace...", currentRadiusKm));

        final double scanRadius = currentRadiusKm;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final FlightScanner.ScanResult res = scanner.scanOnce(MainActivity.this, scanRadius);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            finishScanUi();
                            renderScanResult(res.lat, res.lon, res.aircraft);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            finishScanUi();
                            txtStatus.setText("Scan failed: " + e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void finishScanUi() {
        btnScanNow.setEnabled(true);
        progressScan.setVisibility(View.INVISIBLE);
        updateModeUi(switchContinuous.isChecked());
    }

    private void renderScanResult(double lat, double lon, List<AircraftInfo> list) {
        String timeStr = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        txtStatus.setText(String.format(
                Locale.US,
                "Updated %s — %d airborne within %.0f km",
                timeStr, list.size(), currentRadiusKm));
        txtLocation.setText(String.format(Locale.US, "GPS: %.5f, %.5f", lat, lon));
        txtListHeader.setText(String.format(Locale.US, "Nearby Airborne Objects (%d)", list.size()));

        radarView.setData(list, currentRadiusKm);
        aircraftContainer.removeAllViews();

        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(String.format(
                    Locale.US,
                    "No aircraft or helicopters within %.0f km right now.\nTry tapping 25 km or 50 km above to test wider airspace.",
                    currentRadiusKm));
            empty.setTextColor(Color.parseColor("#94A3B8"));
            empty.setPadding(12, 24, 12, 24);
            aircraftContainer.addView(empty);
            return;
        }

        for (int i = 0; i < list.size(); i++) {
            View card = buildAircraftCard(list.get(i));
            animateCardIn(card, i);
            aircraftContainer.addView(card);
        }
    }

    private void animateCardIn(View view, int index) {
        AnimationSet set = new AnimationSet(true);
        AlphaAnimation alpha = new AlphaAnimation(0f, 1f);
        alpha.setDuration(240L);
        TranslateAnimation slide = new TranslateAnimation(0f, 0f, 28f, 0f);
        slide.setDuration(240L);
        set.addAnimation(alpha);
        set.addAnimation(slide);
        set.setStartOffset(Math.min(index * 45L, 250L));
        view.startAnimation(set);
    }

    private View buildAircraftCard(final AircraftInfo ac) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackgroundColor(Color.parseColor("#1E293B"));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        card.setLayoutParams(params);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAircraftDetails(ac);
            }
        });

        // Left color accent bar
        View accent = new View(this);
        accent.setBackgroundColor(Color.parseColor(ac.isHelicopter() ? "#FB923C" : "#38BDF8"));
        LinearLayout.LayoutParams accentParams = new LinearLayout.LayoutParams(
                10, LinearLayout.LayoutParams.MATCH_PARENT);
        accent.setLayoutParams(accentParams);
        card.addView(accent);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(24, 18, 24, 18);
        content.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Top row: Vehicle badge + Name + Distance
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView title = new TextView(this);
        title.setText((ac.isHelicopter() ? "[HELI] " : "[PLANE] ") + ac.getDisplayName()
                + (ac.airlineName.isEmpty() ? "" : " • " + ac.airlineName));
        title.setTextColor(Color.parseColor(ac.isHelicopter() ? "#FDBA74" : "#7DD3FC"));
        title.setTextSize(15f);
        title.setTypeface(null, Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(title);

        TextView dist = new TextView(this);
        dist.setText(String.format(Locale.US, "%.1f km %s", ac.distanceKm, ac.getCompassDirection()));
        dist.setTextColor(Color.parseColor("#22C55E"));
        dist.setTextSize(13f);
        dist.setTypeface(null, Typeface.BOLD);
        topRow.addView(dist);
        content.addView(topRow);

        TextView route = new TextView(this);
        route.setText(ac.getRouteSummary());
        route.setTextColor(Color.parseColor("#F8FAFC"));
        route.setTextSize(13f);
        route.setPadding(0, 6, 0, 4);
        content.addView(route);

        TextView telemetry = new TextView(this);
        telemetry.setText(ac.getTelemetrySummary());
        telemetry.setTextColor(Color.parseColor("#94A3B8"));
        telemetry.setTextSize(12f);
        content.addView(telemetry);

        card.addView(content);
        return card;
    }

    private void showAircraftDetails(AircraftInfo ac) {
        String altMeters = ac.altitudeFt >= 0
                ? String.format(Locale.US, "%,d ft (%,d m)", ac.altitudeFt, Math.round(ac.altitudeFt * 0.3048))
                : "N/A";
        String speedKmh = ac.groundSpeedKnots >= 0
                ? String.format(Locale.US, "%.0f kt (%.0f km/h)", ac.groundSpeedKnots, ac.groundSpeedKnots * 1.852)
                : "N/A";

        String details = String.format(
                Locale.US,
                "Type: %s (%s)\n"
                        + "Registration: %s\n"
                        + "ICAO Hex: %s\n"
                        + "Airline: %s\n"
                        + "Route: %s\n\n"
                        + "Distance: %.2f km (%s, %.0f°)\n"
                        + "Altitude: %s\n"
                        + "Ground Speed: %s\n"
                        + "Heading: %s\n"
                        + "Coordinates: %.5f, %.5f",
                ac.getVehicleKindLabel(),
                ac.typeCode.isEmpty() ? "Unknown" : ac.typeCode,
                ac.registration.isEmpty() ? "N/A" : ac.registration,
                ac.hex.toUpperCase(Locale.US),
                ac.airlineName.isEmpty() ? "N/A" : ac.airlineName,
                ac.getRouteSummary(),
                ac.distanceKm, ac.getCompassDirection(), ac.bearingDeg,
                altMeters,
                speedKmh,
                ac.trackDeg >= 0 ? String.format(Locale.US, "%.0f°", ac.trackDeg) : "N/A",
                ac.lat, ac.lon);

        new AlertDialog.Builder(this)
                .setTitle(ac.getDisplayName())
                .setMessage(details)
                .setPositiveButton("Close", null)
                .show();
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
                Toast.makeText(this, "Location permission is required to scan airspace", Toast.LENGTH_LONG).show();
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
