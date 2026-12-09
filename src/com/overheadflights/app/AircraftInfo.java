package com.overheadflights.app;

import java.io.Serializable;
import java.util.Locale;

public class AircraftInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    public final String hex;
    public final String callsign;
    public final String registration;
    public final String typeCode;
    public final String category;
    public final double lat;
    public final double lon;
    public final int altitudeFt;
    public final double groundSpeedKnots;
    public final double trackDeg;
    public final double distanceKm;
    public final double bearingDeg;

    public String airlineName = "";
    public String originLabel = "";
    public String destinationLabel = "";

    public AircraftInfo(
            String hex,
            String callsign,
            String registration,
            String typeCode,
            String category,
            double lat,
            double lon,
            int altitudeFt,
            double groundSpeedKnots,
            double trackDeg,
            double distanceKm,
            double bearingDeg) {
        this.hex = hex;
        this.callsign = callsign;
        this.registration = registration;
        this.typeCode = typeCode;
        this.category = category;
        this.lat = lat;
        this.lon = lon;
        this.altitudeFt = altitudeFt;
        this.groundSpeedKnots = groundSpeedKnots;
        this.trackDeg = trackDeg;
        this.distanceKm = distanceKm;
        this.bearingDeg = bearingDeg;
    }

    public String getCompassDirection() {
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int idx = (int) Math.round(((bearingDeg % 360) + 360) % 360 / 45.0) % 8;
        return dirs[idx];
    }

    public boolean isHelicopter() {
        if ("A7".equalsIgnoreCase(category)) {
            return true;
        }
        String t = typeCode.toUpperCase(Locale.US);
        return t.startsWith("H") || t.equals("EC35") || t.equals("EC45") || t.equals("EC55")
                || t.equals("AS50") || t.equals("AS55") || t.equals("AS65") || t.equals("B06")
                || t.equals("B212") || t.equals("B407") || t.equals("B412") || t.equals("B429")
                || t.equals("R22") || t.equals("R44") || t.equals("R66") || t.equals("S76")
                || t.equals("S92") || t.equals("AW39") || t.equals("A139") || t.equals("A109")
                || t.equals("MD52") || t.equals("UH60") || t.equals("MI8") || t.equals("CH47");
    }

    public String getDisplayName() {
        if (!callsign.isEmpty()) {
            return callsign;
        }
        if (!registration.isEmpty()) {
            return registration;
        }
        return hex.toUpperCase(Locale.US);
    }

    public String getVehicleKindLabel() {
        return isHelicopter() ? "Helicopter" : "Aircraft";
    }

    public String getRouteSummary() {
        if (!originLabel.isEmpty() && !destinationLabel.isEmpty()) {
            return originLabel + " -> " + destinationLabel;
        }
        return "Origin/Destination unavailable";
    }

    public String getTelemetrySummary() {
        String altStr = altitudeFt >= 0 ? String.format(Locale.US, "%,d ft", altitudeFt) : "N/A";
        String spdStr = groundSpeedKnots >= 0 ? String.format(Locale.US, "%.0f kt", groundSpeedKnots) : "N/A";
        String hdgStr = trackDeg >= 0 ? String.format(Locale.US, "%.0f°", trackDeg) : "N/A";
        String typeStr = typeCode.isEmpty() ? "Unknown type" : typeCode;
        String regStr = registration.isEmpty() ? "" : (" (" + registration + ")");
        return String.format(
                Locale.US,
                "%.2f km away | %s%s | Alt: %s | Spd: %s | Hdg: %s",
                distanceKm, typeStr, regStr, altStr, spdStr, hdgStr);
    }
}
