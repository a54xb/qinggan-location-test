
package com.qinggan.locationtest;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Binder;
import android.os.Parcel;
import android.os.Handler;
import android.os.Looper;
import android.location.Location;
import android.os.Build;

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

    private IBinder tspBinder;
    private boolean tspBound = false;
    private boolean recording = false;
    private boolean running = false;

    private BufferedWriter writer;
    private File csvFile;

    private double previousLat;
    private double previousLon;
    private boolean hasPreviousLocation;
    private long previousChangeTime = -1;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }

            readVehicleLocation();
            handler.postDelayed(this, 1000);
        }
    };

    private final ServiceConnection tspConnection =
            new ServiceConnection() {

        @Override
        public void onServiceConnected(
                ComponentName name, IBinder service) {

            tspBinder = service;
            sendStatus("青干定位服务：已连接");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            tspBinder = null;
            sendStatus("青干定位服务：已断开");
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();

        startForeground(
                NOTIFICATION_ID,
                createNotification("正在启动原车定位服务")
        );

        running = true;
        bindTspService();
        handler.post(pollTask);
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

        Intent openIntent = new Intent(this, MainActivity.class);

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
                        .setSmallIcon(android.R.drawable.ic_menu_mylocation)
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

    private void bindTspService() {
        try {
            Intent intent = new Intent();

            intent.setComponent(new ComponentName(
                    "com.pateo.tsp.service",
                    "com.pateo.tsp.service.TSPService"
            ));

            tspBound = bindService(
                    intent,
                    tspConnection,
                    BIND_AUTO_CREATE
            );

            if (!tspBound) {
                sendStatus("青干定位服务：绑定失败");
            }

        } catch (Exception e) {
            sendStatus("青干连接异常：" + e.getMessage());
        }
    }

    private void readVehicleLocation() {

        if (tspBinder == null) {
            return;
        }

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

        String rawHex = "";

        try {
            data.writeInterfaceToken(
                    "com.pateo.tsp.ITSPService"
            );

            boolean result = tspBinder.transact(
                    37,
                    data,
                    reply,
                    0
            );

            if (!result) {
                return;
            }

            byte[] raw = reply.marshall();
            rawHex = bytesToHex(raw);

            reply.setDataPosition(0);
            reply.readException();

            int present = reply.readInt();

            if (present == 0) {
                return;
            }

            Location location =
                    Location.CREATOR.createFromParcel(reply);

            if (location == null) {
                return;
            }

            Intent update =
                    new Intent(ACTION_LOCATION_UPDATE);

            update.setPackage(getPackageName());

            update.putExtra(
                    "latitude",
                    location.getLatitude()
            );

            update.putExtra(
                    "longitude",
                    location.getLongitude()
            );

            update.putExtra(
                    "speed",
                    location.getSpeed()
            );

            update.putExtra(
                    "bearing",
                    location.getBearing()
            );

            update.putExtra(
                    "accuracy",
                    location.getAccuracy()
            );

            update.putExtra(
                    "provider",
                    location.getProvider()
            );

            update.putExtra(
                    "location_time",
                    location.getTime()
            );

            update.putExtra("raw_hex", rawHex);

            sendBroadcast(update);

            if (recording) {
                writeLocation(location, rawHex);
            }

        } catch (Exception e) {
            sendStatus("定位读取异常：" + e.getMessage());
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private String bytesToHex(byte[] bytes) {

        if (bytes == null) {
            return "";
        }

        StringBuilder builder = new StringBuilder();

        for (int i = 0; i < bytes.length; i++) {
            builder.append(
                    String.format(
                            Locale.US,
                            "%02X",
                            bytes[i] & 0xFF
                    )
            );
        }

        return builder.toString();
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

            previousLat = 0;
            previousLon = 0;
            hasPreviousLocation = false;
            previousChangeTime = -1;

            recording = true;

            updateNotification("正在后台记录原车定位");

            sendStatus(
                    "开始记录：" + csvFile.getAbsolutePath()
            );

        } catch (Exception e) {
            sendStatus("开始记录失败：" + e.getMessage());
        }
    }

    private void writeLocation(
            Location location, String rawHex) {

        if (writer == null) {
            return;
        }

        try {
            long systemTime = System.currentTimeMillis();

            double lat = location.getLatitude();
            double lon = location.getLongitude();

            String provider = location.getProvider();

            if (provider == null) {
                provider = "";
            }

            String line = String.format(
                    Locale.US,
                    "%d,%d,%.10f,%.10f,%.3f,%s," +
                    "%.3f,%s,%.3f,%s,%.3f,%s,\"%s\",\"%s\"",
                    systemTime,
                    location.getTime(),
                    lat,
                    lon,
                    location.getAccuracy(),
                    location.hasAccuracy(),
                    location.getSpeed(),
                    location.hasSpeed(),
                    location.getBearing(),
                    location.hasBearing(),
                    location.getAltitude(),
                    location.hasAltitude(),
                    provider,
                    rawHex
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

        running = false;

        handler.removeCallbacks(pollTask);
        stopRecording();

        if (tspBound) {
            try {
                unbindService(tspConnection);
            } catch (Exception ignored) {
            }
        }

        stopForeground(true);

        super.onDestroy();
    }
}
