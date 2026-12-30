
package com.qinggan.locationtest;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.IBinder;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.location.Location;
import android.os.Build;
import android.content.Context;
import android.provider.Settings;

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
    public static final String ACTION_START_AMAP_SENDING =
            "com.qinggan.locationtest.START_AMAP_SENDING";
    public static final String ACTION_STOP_AMAP_SENDING =
            "com.qinggan.locationtest.STOP_AMAP_SENDING";
    public static final String ACTION_SEND_AMAP_ONCE =
            "com.qinggan.locationtest.SEND_AMAP_ONCE";

    private static final int NOTIFICATION_ID = 1001;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private TurnByTurnLocationClient turnByTurnClient;

    private boolean recording = false;
    private BufferedWriter writer;
    private File csvFile;

    private HandlerThread amapThread;
    private Handler amapHandler;
    private AmapLocationBridge amapBridge;
    private volatile boolean amapSending = false;
    private volatile boolean middleForeground = false;
    private FloatingSwitchWindow floatingSwitchWindow;

    public static final String ACTION_SHOW_FLOATING = "com.qinggan.locationtest.SHOW_FLOATING";
    public static final String ACTION_HIDE_FLOATING = "com.qinggan.locationtest.HIDE_FLOATING";
    public static final String ACTION_MIDDLE_FOREGROUND = "com.qinggan.locationtest.MIDDLE_FOREGROUND";
    private volatile LocationSnapshot latestLocation;
    private long lastAmapStatusTime;
    private volatile long lastFreshSourceElapsed;
    private volatile long lastAcceptedSourceTimestamp;
    private volatile boolean sourceStale = true;
    private boolean staleWarningSent;

    public static final String ACTION_BOOT_START =
            "com.qinggan.locationtest.BOOT_START";

    private final Runnable launchGaodeAfterBoot = new Runnable() {
        @Override public void run() {
            AmapAppLauncher.open(LocationService.this);
        }
    };

    private final Runnable amapReconnect = new Runnable() {
        @Override public void run() {
            if (amapBridge != null && !amapBridge.isReady()) {
                amapBridge.disconnect();
                amapBridge.connect();
            }
            handler.postDelayed(this, 5000);
        }
    };

    private final Runnable sourceWatchdog = new Runnable() {
        @Override public void run() {
            if (lastFreshSourceElapsed > 0) {
                long age = SystemClock.elapsedRealtime() - lastFreshSourceElapsed;
                if (age >= 5000 && !sourceStale) {
                    sourceStale = true;
                    sendStatus("高德：原车定位数据超过5秒未更新，已暂停发送；等待新数据恢复");
                    updateNotification("原车定位暂时中断，已暂停向高德发送旧坐标");
                } else if (age >= 3000 && age < 5000 && !staleWarningSent) {
                    staleWarningSent = true;
                    sendStatus("高德：原车定位更新变慢，已超过3秒未收到新时间戳");
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    private double previousRawLongitude = Double.NaN;
    private double previousRawLatitude = Double.NaN;
    private long previousTimestamp;
    private double smoothedSpeedMetersPerSecond;

    private static final class LocationSnapshot {
        final long timestamp;
        final double longitudeWgs84;
        final double latitudeWgs84;
        final double altitudeMeters;
        final double speedMetersPerSecond;
        final double bearingDegrees;
        final double accuracyMeters;

        LocationSnapshot(long timestamp, double longitudeWgs84,
                         double latitudeWgs84, double altitudeMeters,
                         double speedMetersPerSecond, double bearingDegrees,
                         double accuracyMeters) {
            this.timestamp = timestamp;
            this.longitudeWgs84 = longitudeWgs84;
            this.latitudeWgs84 = latitudeWgs84;
            this.altitudeMeters = altitudeMeters;
            this.speedMetersPerSecond = speedMetersPerSecond;
            this.bearingDegrees = bearingDegrees;
            this.accuracyMeters = accuracyMeters;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();

        startForeground(
                NOTIFICATION_ID,
                createNotification("正在连接原车定位服务")
        );

        amapThread = new HandlerThread("qinggan-amap-bridge");
        amapThread.start();
        amapHandler = new Handler(amapThread.getLooper());
        amapBridge = new AmapLocationBridge(
                getApplicationContext(),
                message -> handler.post(() -> sendStatus(message))
        );
        amapBridge.connect();
        handler.postDelayed(amapReconnect, 5000);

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
        handler.postDelayed(sourceWatchdog, 1000);
        amapSending = true;
        startRecording();
        if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)) showFloatingSwitch();
        sendStatus("随车模式已启动：启动即自动记录，定位有效时自动对接高德");
        updateNotification("随车模式运行中：记录原车定位并自动对接高德");
    }

    @Override
    public int onStartCommand(
            Intent intent, int flags, int startId) {

        if (intent != null) {
            String action = intent.getAction();

            if (ACTION_SHOW_FLOATING.equals(action)) {
                showFloatingSwitch();
            } else if (ACTION_HIDE_FLOATING.equals(action)) {
                hideFloatingSwitch();
            } else if (ACTION_MIDDLE_FOREGROUND.equals(action)) {
                middleForeground = intent.getBooleanExtra("middle_foreground", false);
            } else if (ACTION_BOOT_START.equals(action)) {
                handler.removeCallbacks(launchGaodeAfterBoot);
                handler.postDelayed(launchGaodeAfterBoot, 15000);
                sendStatus("车机启动完成：中介服务已运行，15秒后自动打开高德");
            } else if (ACTION_START_RECORDING.equals(action)) {
                startRecording();

            } else if (ACTION_STOP_RECORDING.equals(action)) {
                stopRecording();

            } else if (ACTION_START_AMAP_SENDING.equals(action)) {
                amapSending = true;
                if (isSourceDataFresh()) {
                    sendStatus("高德：持续 GPS 对接已开启（等待新鲜原车定位回调）");
                    updateNotification("正在接收新鲜原车定位并向高德发送 GPS 数据");
                } else {
                    sendStatus("高德：发送开关已开启，但原车定位数据已过期；等待新数据后自动恢复");
                    updateNotification("等待原车定位恢复，暂不发送旧坐标");
                }

            } else if (ACTION_STOP_AMAP_SENDING.equals(action)) {
                amapSending = false;
                sendStatus("高德：持续 GPS 对接已停止");
                updateNotification("原车定位服务仍在后台运行");

            } else if (ACTION_SEND_AMAP_ONCE.equals(action)) {
                LocationSnapshot snapshot = latestLocation;
                if (snapshot == null) {
                    sendStatus("高德：尚未收到原车定位，暂时无法单次发送");
                } else if (!isSourceDataFresh()) {
                    sendStatus("高德：原车定位数据已超过5秒未更新，拒绝发送旧坐标");
                } else {
                    queueAmapSend(snapshot, true);
                }

            } else if (ACTION_STOP_SERVICE.equals(action)) {
                amapSending = false;
                stopRecording();
                stopSelf();
            }
        }

        return START_STICKY;
    }

    private void showFloatingSwitch() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            sendStatus("悬浮按钮尚未授权；自动记录和高德定位服务仍正常运行");
            return;
        }
        if (floatingSwitchWindow == null) {
            floatingSwitchWindow = new FloatingSwitchWindow(this, () -> {
                if (middleForeground) {
                    AmapAppLauncher.open(LocationService.this);
                } else {
                    Intent openMiddle = new Intent(LocationService.this, MainActivity.class);
                    openMiddle.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    try { startActivity(openMiddle); }
                    catch (Exception e) { sendStatus("切回青干定位界面失败：" + e.getClass().getSimpleName()); }
                }
            });
        }
        floatingSwitchWindow.show();
        sendStatus("双向悬浮切换按钮已显示；点击可在高德与青干定位之间切换");
    }

    private void hideFloatingSwitch() {
        if (floatingSwitchWindow != null) {
            floatingSwitchWindow.hide();
            floatingSwitchWindow = null;
        }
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
                        .addAction(
                                android.R.drawable.ic_menu_mapmode,
                                "打开高德",
                                PendingIntent.getActivity(
                                        this,
                                        2025,
                                        new Intent(this, AmapLaunchActivity.class),
                                        pendingFlags
                                )
                        )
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
            String guideState
    ) {

        if (timestamp <= 0) {
            sendStatus("原车定位：收到无效时间戳，已丢弃该条数据");
            return;
        }
        if (lastAcceptedSourceTimestamp > 0 && timestamp < lastAcceptedSourceTimestamp) {
            sendStatus("原车定位：源时间戳发生回退，已丢弃旧数据");
            return;
        }
        boolean sourceTimestampAdvanced = timestamp > lastAcceptedSourceTimestamp;
        if (sourceTimestampAdvanced) {
            lastAcceptedSourceTimestamp = timestamp;
            lastFreshSourceElapsed = SystemClock.elapsedRealtime();
            boolean wasStale = sourceStale;
            sourceStale = false;
            staleWarningSent = false;
            if (wasStale && amapSending) {
                sendStatus("高德：收到恢复后的新鲜定位，已自动恢复发送");
                updateNotification("原车定位已恢复，正在向高德发送新数据");
            }
        }

        Intent update = new Intent(ACTION_LOCATION_UPDATE);
        update.setPackage(getPackageName());
        update.putExtra("latitude", latitude);
        update.putExtra("longitude", longitude);
        update.putExtra("raw_longitude", rawLongitude);
        update.putExtra("raw_latitude", rawLatitude);
        update.putExtra("accuracy_raw", accuracy);
        update.putExtra("speed_raw", speed);
        update.putExtra("bearing_raw", bearing);
        update.putExtra("altitude_raw", altitude);
        update.putExtra("provider", "Qinggan TurnByTurn");
        update.putExtra("location_time_raw", timestamp);
        update.putExtra("guide_state", guideState == null ? "" : guideState);
        sendBroadcast(update);

        double derivedSpeed = calculateSpeedMetersPerSecond(
                rawLongitude, rawLatitude, timestamp
        );
        double safeBearing = (bearing >= 0 && bearing <= 360) ? (bearing % 360) : 0.0;
        double safeAccuracy = (accuracy > 0 && accuracy <= 1000)
                ? accuracy : 20.0;
        double safeAltitude = isFinite(altitude) ? altitude : 0.0;

        if (sourceTimestampAdvanced
                && isFinite(rawLongitude) && isFinite(rawLatitude)
                && rawLongitude >= -180 && rawLongitude <= 180
                && rawLatitude >= -90 && rawLatitude <= 90
                && rawLongitude != 0 && rawLatitude != 0) {
            latestLocation = new LocationSnapshot(
                    timestamp, rawLongitude, rawLatitude, safeAltitude,
                    derivedSpeed, safeBearing, safeAccuracy
            );
            if (amapSending) {
                queueAmapSend(latestLocation, false);
            }
        }

        if (recording) {
            writeLocation(timestamp, latitude, longitude,
                    rawLongitude, rawLatitude, accuracy,
                    speed, bearing, altitude, guideState);
        }
    }


    private synchronized double calculateSpeedMetersPerSecond(
            double longitude, double latitude, long timestamp) {
        if (!isFinite(longitude) || !isFinite(latitude)
                || longitude < -180 || longitude > 180
                || latitude < -90 || latitude > 90) {
            return 0.0;
        }

        double result = 0.0;
        if (previousTimestamp > 0 && timestamp > previousTimestamp) {
            long deltaMs = timestamp - previousTimestamp;
            if (deltaMs >= 200 && deltaMs <= 5000
                    && isFinite(previousRawLongitude)
                    && isFinite(previousRawLatitude)) {
                double distance = distanceMeters(
                        previousRawLongitude, previousRawLatitude,
                        longitude, latitude
                );
                double measured = distance / (deltaMs / 1000.0);
                if (distance >= 1.2 && measured <= 55.0) {
                    smoothedSpeedMetersPerSecond =
                            smoothedSpeedMetersPerSecond <= 0.01
                                    ? measured
                                    : smoothedSpeedMetersPerSecond * 0.65 + measured * 0.35;
                } else {
                    smoothedSpeedMetersPerSecond = 0.0;
                }
                result = smoothedSpeedMetersPerSecond;
            }
        }

        previousRawLongitude = longitude;
        previousRawLatitude = latitude;
        previousTimestamp = timestamp;
        return result;
    }

    private boolean isSourceDataFresh() {
        long last = lastFreshSourceElapsed;
        return last > 0 && !sourceStale
                && SystemClock.elapsedRealtime() - last < 5000;
    }

    private boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private double distanceMeters(double lon1, double lat1,
                                  double lon2, double lat2) {
        final double earthRadius = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        a = Math.max(0.0, Math.min(1.0, a));
        return earthRadius * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
    }

    private void queueAmapSend(LocationSnapshot snapshot, boolean single) {
        Handler target = amapHandler;
        if (target == null || snapshot == null) return;

        target.post(() -> {
            try {
                if (!isSourceDataFresh()) {
                    if (single) sendStatus("高德：定位数据已过期，拒绝发送旧坐标");
                    return;
                }
                if (amapBridge == null || !amapBridge.isReady()) {
                    long now = System.currentTimeMillis();
                    if (single || now - lastAmapStatusTime >= 5000) {
                        lastAmapStatusTime = now;
                        sendStatus("高德：ISetter 尚未就绪，数据暂未发送");
                    }
                    return;
                }

                amapBridge.sendGpsLocation(
                        snapshot.longitudeWgs84,
                        snapshot.latitudeWgs84,
                        snapshot.timestamp,
                        snapshot.altitudeMeters,
                        snapshot.speedMetersPerSecond,
                        snapshot.bearingDegrees,
                        snapshot.accuracyMeters
                );

                long now = System.currentTimeMillis();
                if (single || now - lastAmapStatusTime >= 5000) {
                    lastAmapStatusTime = now;
                    sendStatus(String.format(
                            Locale.US,
                            "高德：GPS 数据已提交（尚需观察地图是否采纳）\nWGS-84：%.8f, %.8f\n速度估算：%.2f m/s\n精度：%.2f m",
                            snapshot.longitudeWgs84,
                            snapshot.latitudeWgs84,
                            snapshot.speedMetersPerSecond,
                            snapshot.accuracyMeters
                    ));
                }
            } catch (Exception e) {
                sendStatus("高德：GPS 数据提交失败：" + e.getMessage());
            }
        });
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
                        "system_receive_time_ms,source_timestamp_raw," +
                        "latitude,longitude,raw_longitude,raw_latitude," +
                        "accuracy_raw,speed_raw,bearing_raw,altitude_raw,guide_state"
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
            long timestamp,
            double latitude,
            double longitude,
            double rawLongitude,
            double rawLatitude,
            float accuracy,
            int speed,
            int bearing,
            double altitude,
            String guideState
    ) {

        if (writer == null) return;

        try {
            String line = String.format(
                    Locale.US,
                    "%d,%d,%.10f,%.10f,%.10f,%.10f,%.6f,%d,%d,%.6f,%s",
                    System.currentTimeMillis(),
                    timestamp,
                    latitude,
                    longitude,
                    rawLongitude,
                    rawLatitude,
                    accuracy,
                    speed,
                    bearing,
                    altitude,
                    csvQuote(guideState == null ? "" : guideState)
            );
            writer.write(line);
            writer.newLine();
            writer.flush();
        } catch (Exception e) {
            sendStatus("写入记录失败：" + e.getMessage());
        }
    }

    private String csvQuote(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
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
        hideFloatingSwitch();
        handler.removeCallbacks(sourceWatchdog);
        handler.removeCallbacks(amapReconnect);

        amapSending = false;
        if (turnByTurnClient != null) {
            turnByTurnClient.disconnect();
            turnByTurnClient = null;
        }

        if (amapBridge != null) {
            amapBridge.disconnect();
            amapBridge = null;
        }

        if (amapThread != null) {
            amapThread.quitSafely();
            amapThread = null;
            amapHandler = null;
        }

        stopForeground(true);

        super.onDestroy();
    }
}
