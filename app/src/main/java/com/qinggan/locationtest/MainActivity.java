
package com.qinggan.locationtest;

import android.app.Activity;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.Handler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.location.Location;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.graphics.Typeface;
import android.os.SystemClock;

import java.io.File;
import java.io.FileWriter;
import java.io.BufferedWriter;
import java.lang.reflect.Method;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final String DESCRIPTOR =
            "com.pateo.tsp.ITSPService";

    private static final int TRANSACTION_GET_LOCATION = 37;

    private IBinder tspBinder;
    private boolean connected = false;

    private Handler handler = new Handler();

    private TextView statusText;
    private TextView locationText;
    private TextView recordText;

    private Button startButton;
    private Button stopButton;

    private BufferedWriter writer;
    private File logFile;
    private boolean recording = false;

    private double previousLat = Double.NaN;
    private double previousLon = Double.NaN;
    private long previousChangeElapsed = 0;

    private long recordCount = 0;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            readLocation();
            handler.postDelayed(this, 1000);
        }
    };

    private final ServiceConnection connection =
            new ServiceConnection() {

        @Override
        public void onServiceConnected(
                ComponentName name, IBinder service) {
            tspBinder = service;
            connected = true;
            statusText.setText("青干定位服务：已连接");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            tspBinder = null;
            connected = false;
            statusText.setText("青干定位服务：连接断开");
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        buildScreen();

        Intent intent = new Intent();
        intent.setComponent(new ComponentName(
                "com.pateo.tsp.service",
                "com.pateo.tsp.service.TSPService"
        ));

        boolean result = bindService(
                intent, connection, Context.BIND_AUTO_CREATE);

        statusText.setText(result
                ? "正在连接青干定位服务……"
                : "连接请求失败");

        handler.post(pollTask);
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(22, 22, 22, 22);

        TextView title = new TextView(this);
        title.setText("青干原车定位记录");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        statusText = new TextView(this);
        statusText.setTextSize(17);
        statusText.setPadding(0, 20, 0, 20);
        root.addView(statusText);

        locationText = new TextView(this);
        locationText.setTextSize(17);
        locationText.setText("等待定位数据……");
        root.addView(locationText);

        startButton = new Button(this);
        startButton.setText("开始记录");
        root.addView(startButton);

        stopButton = new Button(this);
        stopButton.setText("停止记录");
        stopButton.setEnabled(false);
        root.addView(stopButton);

        recordText = new TextView(this);
        recordText.setTextSize(15);
        recordText.setPadding(0, 20, 0, 10);
        root.addView(recordText);

        startButton.setOnClickListener(v -> startRecording());
        stopButton.setOnClickListener(v -> stopRecording());

        scroll.addView(root);
        setContentView(scroll);
    }

    private Location getCurrentLocation() {
        if (tspBinder == null || !tspBinder.isBinderAlive()) {
            return null;
        }

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

        try {
            data.writeInterfaceToken(DESCRIPTOR);

            boolean sent = tspBinder.transact(
                    TRANSACTION_GET_LOCATION,
                    data,
                    reply,
                    0
            );

            if (!sent) {
                return null;
            }

            reply.readException();

            int present = reply.readInt();

            if (present == 0) {
                return null;
            }

            return Location.CREATOR.createFromParcel(reply);

        } catch (Exception e) {
            statusText.setText("读取失败：" + e.getMessage());
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void readLocation() {
        if (!connected) {
            return;
        }

        Location loc = getCurrentLocation();

        if (loc == null) {
            locationText.setText("暂时没有读取到定位数据");
            return;
        }

        double lat = loc.getLatitude();
        double lon = loc.getLongitude();

        locationText.setText(
                "纬度：" + lat +
                "\n经度：" + lon +
                "\n精度：" + loc.getAccuracy() + " 米" +
                "\n速度：" + loc.getSpeed() + " 米/秒" +
                "\n方向：" + loc.getBearing() +
                "\n来源：" + loc.getProvider() +
                "\n定位时间：" + loc.getTime()
        );

        if (recording) {
            saveLocation(loc);
        }
    }

    private boolean getFlag(Location loc, String methodName) {
        try {
            Method method = Location.class.getMethod(methodName);
            return (Boolean) method.invoke(loc);
        } catch (Exception e) {
            return false;
        }
    }

    private void startRecording() {
        try {
            File dir = getExternalFilesDir(null);

            if (dir == null) {
                dir = getFilesDir();
            }

            logFile = new File(dir, "qinggan_location.csv");

            writer = new BufferedWriter(
                    new FileWriter(logFile, false));

            writer.write(
                "system_time_ms,location_time_ms,latitude,longitude," +
                "accuracy,has_accuracy,speed,has_speed,bearing," +
                "has_bearing,altitude,has_altitude,provider," +
                "distance_m,coordinate_change_interval_ms,coordinate_changed"
            );
            writer.newLine();
            writer.flush();

            previousLat = Double.NaN;
            previousLon = Double.NaN;
            previousChangeElapsed = 0;
            recordCount = 0;

            recording = true;
            startButton.setEnabled(false);
            stopButton.setEnabled(true);

            recordText.setText("正在记录……\n文件：" +
                    logFile.getAbsolutePath());

        } catch (Exception e) {
            recordText.setText("创建记录文件失败：" + e.getMessage());
        }
    }

    private void saveLocation(Location loc) {
        if (writer == null) return;

        long now = System.currentTimeMillis();
        long elapsed = SystemClock.elapsedRealtime();

        double lat = loc.getLatitude();
        double lon = loc.getLongitude();

        boolean changed = false;
        double distance = 0;
        long changeInterval = -1;

        if (!Double.isNaN(previousLat)) {
            float[] results = new float[1];

            Location.distanceBetween(
                    previousLat, previousLon,
                    lat, lon, results);

            distance = results[0];

            if (lat != previousLat || lon != previousLon) {
                changed = true;

                if (previousChangeElapsed > 0) {
                    changeInterval =
                            elapsed - previousChangeElapsed;
                }

                previousChangeElapsed = elapsed;
                previousLat = lat;
                previousLon = lon;
            }
        } else {
            previousLat = lat;
            previousLon = lon;
            previousChangeElapsed = elapsed;
        }

        try {
            writer.write(String.format(Locale.US,
                    "%d,%d,%.10f,%.10f,%.3f,%b,%.3f,%b,%.3f,%b,%.3f,%b,\"%s\",%.3f,%d,%b",
                    now,
                    loc.getTime(),
                    lat,
                    lon,
                    loc.getAccuracy(),
                    getFlag(loc, "hasAccuracy"),
                    loc.getSpeed(),
                    getFlag(loc, "hasSpeed"),
                    loc.getBearing(),
                    getFlag(loc, "hasBearing"),
                    loc.getAltitude(),
                    getFlag(loc, "hasAltitude"),
                    loc.getProvider() == null ? "" : loc.getProvider(),
                    distance,
                    changeInterval,
                    changed
            ));

            writer.newLine();
            writer.flush();

            recordCount++;

            recordText.setText(
                    "记录状态：正在记录" +
                    "\n记录条数：" + recordCount +
                    "\n本次坐标变化：" + String.format(Locale.US, "%.2f", distance) + " 米" +
                    "\n坐标是否变化：" + (changed ? "是" : "否") +
                    "\n变化间隔：" +
                    (changeInterval < 0 ? "首次记录" : changeInterval + " 毫秒") +
                    "\n保存位置：" + logFile.getAbsolutePath()
            );

        } catch (Exception e) {
            recordText.setText("写入失败：" + e.getMessage());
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

            recordText.setText(
                    "记录已停止" +
                    "\n总记录数：" + recordCount +
                    "\n文件位置：" +
                    (logFile == null ? "" : logFile.getAbsolutePath())
            );

        } catch (Exception e) {
            recordText.setText("关闭记录失败：" + e.getMessage());
        }

        startButton.setEnabled(true);
        stopButton.setEnabled(false);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(pollTask);

        if (recording) {
            stopRecording();
        }

        if (connected) {
            unbindService(connection);
        }

        super.onDestroy();
    }
}
