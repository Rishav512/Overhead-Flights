package com.overheadflights.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class FlightRadarClient {

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final double EARTH_RADIUS_KM = 6371.0;

    private static class RouteCacheEntry {
        final String airlineName;
        final String origin;
        final String destination;
        final long fetchedAtMs;

        RouteCacheEntry(String airlineName, String origin, String destination) {
            this.airlineName = airlineName;
            this.origin = origin;
            this.destination = destination;
            this.fetchedAtMs = System.currentTimeMillis();
        }
    }

    private static final Map<String, RouteCacheEntry> ROUTE_CACHE = new ConcurrentHashMap<>();
    private static final long ROUTE_CACHE_TTL_MS = 30 * 60 * 1000L;

    public List<AircraftInfo> fetchNearbyAirborne(double myLat, double myLon, double radiusKm) throws IOException {
        // 1 nautical mile = 1.852 km; query slightly wider and filter strictly by Haversine distance
        int radiusNm = Math.max(1, (int) Math.ceil(radiusKm / 1.852));
        String primaryUrl = String.format(
                Locale.US,
                "https://api.adsb.lol/v2/lat/%.6f/lon/%.6f/dist/%d",
                myLat, myLon, radiusNm);
        String fallbackUrl = String.format(
                Locale.US,
                "https://opendata.adsb.fi/api/v2/lat/%.6f/lon/%.6f/dist/%d",
                myLat, myLon, radiusNm);

        String body;
        try {
            body = httpGet(primaryUrl);
        } catch (IOException primaryErr) {
            body = httpGet(fallbackUrl);
        }

        List<AircraftInfo> results = new ArrayList<>();

        try {
            JSONObject root = new JSONObject(body);
            JSONArray acArray = root.optJSONArray("ac");
            if (acArray == null) {
                acArray = root.optJSONArray("aircraft");
            }
            if (acArray == null) {
                return results;
            }

            for (int i = 0; i < acArray.length(); i++) {
                JSONObject item = acArray.optJSONObject(i);
                if (item == null || !item.has("lat") || !item.has("lon")) {
                    continue;
                }

                // Skip aircraft parked on the ground
                Object altObj = item.opt("alt_baro");
                if (altObj instanceof String && "ground".equalsIgnoreCase((String) altObj)) {
                    continue;
                }

                double acLat = item.optDouble("lat", Double.NaN);
                double acLon = item.optDouble("lon", Double.NaN);
                if (Double.isNaN(acLat) || Double.isNaN(acLon)) {
                    continue;
                }

                double distKm = haversineKm(myLat, myLon, acLat, acLon);
                if (distKm > radiusKm) {
                    continue;
                }
                double bearing = bearingDeg(myLat, myLon, acLat, acLon);

                int altFt = (altObj instanceof Number) ? ((Number) altObj).intValue() : -1;
                String hex = item.optString("hex", "").trim();
                String callsign = item.optString("flight", "").trim();
                String registration = item.optString("r", "").trim();
                String typeCode = item.optString("t", "").trim();
                String category = item.optString("category", "").trim();
                double gs = item.optDouble("gs", -1.0);
                double track = item.optDouble("track", -1.0);

                AircraftInfo info = new AircraftInfo(
                        hex, callsign, registration, typeCode, category,
                        acLat, acLon, altFt, gs, track, distKm, bearing);

                if (!callsign.isEmpty()) {
                    enrichRoute(info);
                }

                results.add(info);
            }
        } catch (Exception e) {
            throw new IOException("Failed to parse aircraft data: " + e.getMessage(), e);
        }

        Collections.sort(results, new Comparator<AircraftInfo>() {
            @Override
            public int compare(AircraftInfo a, AircraftInfo b) {
                return Double.compare(a.distanceKm, b.distanceKm);
            }
        });

        return results;
    }

    private void enrichRoute(AircraftInfo info) {
        String key = info.callsign.toUpperCase(Locale.US);
        RouteCacheEntry cached = ROUTE_CACHE.get(key);
        if (cached != null && (System.currentTimeMillis() - cached.fetchedAtMs) < ROUTE_CACHE_TTL_MS) {
            info.airlineName = cached.airlineName;
            info.originLabel = cached.origin;
            info.destinationLabel = cached.destination;
            return;
        }

        try {
            String encoded = URLEncoder.encode(key, "UTF-8");
            String body = httpGet("https://api.adsbdb.com/v0/callsign/" + encoded);
            JSONObject root = new JSONObject(body);
            JSONObject response = root.optJSONObject("response");
            if (response == null) {
                ROUTE_CACHE.put(key, new RouteCacheEntry("", "", ""));
                return;
            }

            JSONObject route = response.optJSONObject("flightroute");
            if (route == null) {
                ROUTE_CACHE.put(key, new RouteCacheEntry("", "", ""));
                return;
            }

            String airlineName = "";
            JSONObject airline = route.optJSONObject("airline");
            if (airline != null) {
                airlineName = airline.optString("name", "").trim();
            }

            String origin = formatAirport(route.optJSONObject("origin"));
            String dest = formatAirport(route.optJSONObject("destination"));

            ROUTE_CACHE.put(key, new RouteCacheEntry(airlineName, origin, dest));
            info.airlineName = airlineName;
            info.originLabel = origin;
            info.destinationLabel = dest;
        } catch (Exception ignored) {
            // Route lookup is best-effort; private flights & helicopters often have no filed route
        }
    }

    private static String formatAirport(JSONObject airport) {
        if (airport == null) {
            return "";
        }
        String iata = airport.optString("iata_code", "").trim();
        String icao = airport.optString("icao_code", "").trim();
        String city = airport.optString("municipality", "").trim();
        String name = airport.optString("name", "").trim();

        String code = !iata.isEmpty() ? iata : icao;
        String place = !city.isEmpty() ? city : name;
        if (!code.isEmpty() && !place.isEmpty()) {
            return code + " (" + place + ")";
        }
        return !code.isEmpty() ? code : place;
    }

    private static String httpGet(String urlStr) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "OverheadFlightsAndroid/1.0");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " from " + urlStr);
            }

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
                return sb.toString();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    public static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }
}
