
package com.qinggan.locationtest;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.IBinder;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.location.Location;
import android.os.Build;
import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.io.BufferedWriter;
import java.io.IOException;
import java.util.Locale;

public class LocationService extends Service {

    public static final String ACTION_START_RECORDING =
            "com.qinggan.locationtest.START_RECORDING";

    public static final String ACTION_STOP_RECORDING =
            "com.qinggan.locationtest.STOP_RECORDING";

    public static final String ACTION_STOP_SERVICE =
            "com.qinggan.locationtest.STOP_SERVICE";

    public static final String ACTION_LOCATION_UPDATE =
            "com.qinggan.locationtest.LOCATION_UPDATE";

    private static final int NOTIFICATION_ID = 1001;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private TurnByTurnLocationClient turnByTurnClient;

    private boolean recording = false;
    private BufferedWriter writer;
    private File csvFile;

    @Override
    public void onCreate() {
        super.onCreate();

        startForeground(
                NOTIFICATION_ID,
                createNotification("正在连接原车定位服务")
        );

        turnByTurnClient = new TurnByTurnLocationClient(
                getApplicationContext(),
                new TurnByTurnLocationClient.Listener() {

            @Override
            public void onStatus(String message) {
                handler.post(() -> sendStatus(message));
            }

            @Override
            public void onLocation(
                    long timestamp,
                    int bearing,
                    int speed,
                    double longitude,
                    double latitude,
                    double rawLatitude,
                    double rawLongitude,
                    double altitude,
                    float accuracy,
                    String extra
            ) {
                handler.post(() -> processVehicleLocation(
                        timestamp,
                        bearing,
                        speed,
                        longitude,
                        latitude,
                        rawLatitude,
                        rawLongitude,
                        altitude,
                        accuracy,
                        extra
                ));
            }
        });

        turnByTurnClient.connect();
    }

    @Override
    public int onStartCommand(
            Intent intent, int flags, int startId) {

        if (intent != null) {
            String action = intent.getAction();

            if (ACTION_START_RECORDING.equals(action)) {
                startRecording();

            } else if (ACTION_STOP_RECORDING.equals(action)) {
                stopRecording();

            } else if (ACTION_STOP_SERVICE.equals(action)) {
                stopRecording();
                stopSelf();
            }
        }

        return START_STICKY;
    }

    private Notification createNotification(String message) {

        Intent openIntent =
                new Intent(this, MainActivity.class);

        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;

        if (Build.VERSION.SDK_INT >= 23) {
            pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        }

        PendingIntent pendingIntent =
                PendingIntent.getActivity(
                        this,
                        0,
                        openIntent,
                        pendingFlags
                );

        Notification.Builder builder =
                new Notification.Builder(this)
                        .setContentTitle("青干原车定位测试")
                        .setContentText(message)
                        .setSmallIcon(
                                android.R.drawable.ic_menu_mylocation
                        )
                        .setContentIntent(pendingIntent)
                        .setOngoing(true);

        return builder.build();
    }

    private void updateNotification(String message) {

        NotificationManager manager =
                (NotificationManager)
                        getSystemService(NOTIFICATION_SERVICE);

        if (manager != null) {
            manager.notify(
                    NOTIFICATION_ID,
                    createNotification(message)
            );
        }
    }

    private void processVehicleLocation(
            long timestamp,
            int bearing,
            int speed,
            double longitude,
            double latitude,
            double rawLatitude,
            double rawLongitude,
            double altitude,
            float accuracy,
            String extra
    ) {

        if (latitude == 0.0 && longitude == 0.0) {
            return;
        }

        Location location = new Location("turnbyturn");

        location.setTime(timestamp);
        location.setLatitude(latitude);
        location.setLongitude(longitude);

        if (accuracy >= 0) {
            location.setAccuracy(accuracy);
        }

        if (speed >= 0) {
            location.setSpeed((float) speed);
        }

        if (bearing >= 0) {
            location.setBearing((float) bearing);
        }

        location.setAltitude(altitude);

        Intent update =
                new Intent(ACTION_LOCATION_UPDATE);

        update.setPackage(getPackageName());

        update.putExtra("latitude", latitude);
        update.putExtra("longitude", longitude);
        update.putExtra("speed", (float) speed);
        update.putExtra("bearing", (float) bearing);
        update.putExtra("accuracy", accuracy);
        update.putExtra("provider", "TurnByTurn");
        update.putExtra("location_time", timestamp);

        update.putExtra("raw_latitude", rawLatitude);
        update.putExtra("raw_longitude", rawLongitude);
        update.putExtra("altitude", altitude);
        update.putExtra("extra", extra == null ? "" : extra);

        sendBroadcast(update);

        if (recording) {
            writeLocation(
                    location,
                    rawLatitude,
                    rawLongitude,
                    extra
            );
        }
    }

    private void startRecording() {

        if (recording) {
            return;
        }

        try {
            File directory = getExternalFilesDir(null);

            if (directory == null) {
                directory = getFilesDir();
            }

            csvFile = new File(
                    directory,
                    "qinggan_location.csv"
            );

            boolean writeHeader =
                    !csvFile.exists() || csvFile.length() == 0;

            writer = new BufferedWriter(
                    new FileWriter(csvFile, true)
            );

            if (writeHeader) {
                writer.write(
                        "system_time_ms,location_time_ms," +
                        "latitude,longitude,accuracy,has_accuracy," +
                        "speed,has_speed,bearing,has_bearing," +
                        "altitude,has_altitude,provider," +
                        "raw_parcel_hex"
                );

                writer.newLine();
            }

            writer.flush();
            recording = true;

            updateNotification("正在后台记录原车 TurnByTurn 定位");

            sendStatus(
                    "开始记录：" + csvFile.getAbsolutePath()
            );

        } catch (Exception e) {
            sendStatus("开始记录失败：" + e.getMessage());

            try {
                if (writer != null) {
                    writer.close();
                }
            } catch (Exception ignored) {
            }

            writer = null;
            recording = false;
        }
    }

    private void writeLocation(
            Location location,
            double rawLatitude,
            double rawLongitude,
            String extra
    ) {

        if (writer == null) {
            return;
        }

        try {
            long systemTime = System.currentTimeMillis();

            String provider = "TurnByTurn";

            String extraText = extra == null ? "" : extra;

            String line = String.format(
                    Locale.US,
                    "%d,%d,%.10f,%.10f,%.3f,%s," +
                    "%.3f,%s,%.3f,%s,%.3f,%s,\"%s\",\"%s\"",
                    systemTime,
                    location.getTime(),
                    location.getLatitude(),
                    location.getLongitude(),
                    location.getAccuracy(),
                    location.hasAccuracy(),
                    location.getSpeed(),
                    location.hasSpeed(),
                    location.getBearing(),
                    location.hasBearing(),
                    location.getAltitude(),
                    location.hasAltitude(),
                    provider,
                    extraText.replace("\"", "\"\"")
            );

            writer.write(line);
            writer.newLine();
            writer.flush();

        } catch (Exception e) {
            sendStatus("写入记录失败：" + e.getMessage());
        }
    }

    private void stopRecording() {

        recording = false;

        try {
            if (writer != null) {
                writer.flush();
                writer.close();
                writer = null;
            }

            sendStatus("记录已停止");

        } catch (IOException e) {
            sendStatus("停止记录异常：" + e.getMessage());
        }

        updateNotification("原车定位服务仍在后台运行");
    }

    private void sendStatus(String message) {

        Intent intent = new Intent(
                "com.qinggan.locationtest.SERVICE_STATUS"
        );

        intent.setPackage(getPackageName());
        intent.putExtra("message", message);

        sendBroadcast(intent);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return new Binder();
    }

    @Override
    public void onDestroy() {

        stopRecording();

        if (turnByTurnClient != null) {
            turnByTurnClient.disconnect();
            turnByTurnClient = null;
        }

        stopForeground(true);

        super.onDestroy();
    }
}
