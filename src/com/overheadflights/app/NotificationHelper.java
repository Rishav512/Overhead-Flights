package com.overheadflights.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class NotificationHelper {

    public static final String CHANNEL_ALERTS = "flight_alerts";
    public static final String CHANNEL_RADAR = "radar_status";
    public static final int SERVICE_NOTIFICATION_ID = 1001;

    public static void ensureChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }

        if (nm.getNotificationChannel(CHANNEL_ALERTS) == null) {
            NotificationChannel alerts = new NotificationChannel(
                    CHANNEL_ALERTS,
                    "Overhead Aircraft Alerts",
                    NotificationManager.IMPORTANCE_HIGH);
            alerts.setDescription("Notifications when a plane or helicopter enters your 5 km radius");
            nm.createNotificationChannel(alerts);
        }

        if (nm.getNotificationChannel(CHANNEL_RADAR) == null) {
            NotificationChannel radar = new NotificationChannel(
                    CHANNEL_RADAR,
                    "Background Radar Status",
                    NotificationManager.IMPORTANCE_LOW);
            radar.setDescription("Shows when continuous 5 km radar scanning is active");
            nm.createNotificationChannel(radar);
        }
    }

    public static Notification buildServiceNotification(Context context, String statusText) {
        ensureChannels(context);

        Intent openIntent = new Intent(context, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(
                context, 0, openIntent, PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(context, FlightMonitorService.class);
        stopIntent.setAction(FlightMonitorService.ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                context, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL_RADAR)
                : new Notification.Builder(context);

        return builder
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle("Overhead Flights Radar Active")
                .setContentText(statusText)
                .setContentIntent(openPending)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause, "Stop", stopPending).build())
                .setOngoing(true)
                .build();
    }

    public static void showAircraftAlert(Context context, AircraftInfo ac) {
        ensureChannels(context);
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }

        Intent openIntent = new Intent(context, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(
                context, 0, openIntent, PendingIntent.FLAG_IMMUTABLE);

        String title = ac.getVehicleKindLabel() + " Overhead: " + ac.getDisplayName();
        String airlinePrefix = ac.airlineName.isEmpty() ? "" : (ac.airlineName + "\n");
        String body = airlinePrefix + ac.getRouteSummary() + "\n" + ac.getTelemetrySummary();

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL_ALERTS)
                : new Notification.Builder(context);

        Notification notification = builder
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(title)
                .setContentText(ac.getRouteSummary())
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(openPending)
                .setAutoCancel(true)
                .build();

        int notifId = (ac.hex != null && !ac.hex.isEmpty())
                ? ac.hex.hashCode()
                : (int) (System.currentTimeMillis() & 0x7FFFFFFF);
        nm.notify(notifId, notification);
    }
}
