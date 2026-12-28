
package com.qinggan.locationtest;

import android.app.Activity;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Handler;
import android.content.Intent;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.location.Location;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.graphics.Color;
import android.widget.ScrollView;

import java.io.File;
import java.io.FileWriter;
import java.io.BufferedWriter;
import java.io.IOException;
import java.util.Locale;

public class MainActivity extends Activity {

    private TextView statusText;
    private TextView locationText;
    private TextView amapText;
    private Button startButton;
    private Button stopButton;

    private final Handler handler = new Handler();

    private IBinder tspBinder;
    private IBinder amapBinder;
    private IBinder setterBinder;

    private boolean tspBound = false;
    private boolean amapBound = false;
    private boolean recording = false;

    private BufferedWriter writer;
    private File csvFile;

    private double previousLat = 0;
    private double previousLon = 0;
    private boolean hasPreviousLocation = false;
    private long previousChangeTime = -1;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            readVehicleLocation();
            handler.postDelayed(this, 1000);
        }
    };

    private final ServiceConnection tspConnection =
            new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name,
                                       IBinder service) {
            tspBinder = service;
            statusText.setText("青干定位服务：已连接");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            tspBinder = null;
            statusText.setText("青干定位服务：已断开");
        }
    };

    private final ServiceConnection amapConnection =
            new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name,
                                       IBinder service) {
            amapBinder = service;
            amapText.setText("高德服务：已连接，正在获取 ISetter");
            getAmapSetter();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            amapBinder = null;
            setterBinder = null;
            amapText.setText("高德服务：已断开");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        createInterface();
        bindTspService();
        bindAmapService();

        handler.post(pollTask);
    }

    private void createInterface() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 24, 24, 24);
        layout.setBackgroundColor(Color.WHITE);

        statusText = new TextView(this);
        statusText.setTextColor(Color.BLACK);
        statusText.setTextSize(18);
        statusText.setText("青干定位服务：正在连接");
        layout.addView(statusText);

        amapText = new TextView(this);
        amapText.setTextColor(Color.BLACK);
        amapText.setTextSize(18);
        amapText.setText("高德服务：正在连接");
        layout.addView(amapText);

        locationText = new TextView(this);
        locationText.setTextColor(Color.BLACK);
        locationText.setTextSize(16);
        locationText.setText("正在读取原车定位...");
        layout.addView(locationText);

        startButton = new Button(this);
        startButton.setText("开始记录");
        layout.addView(startButton);

        stopButton = new Button(this);
        stopButton.setText("停止记录");
        layout.addView(stopButton);

        startButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startRecording();
            }
        });

        stopButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopRecording();
            }
        });

        scroll.addView(layout);
        setContentView(scroll);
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
                statusText.setText("青干定位服务：绑定失败");
            }
        } catch (Exception e) {
            statusText.setText("青干连接异常：" + e.getMessage());
        }
    }

    private void bindAmapService() {
        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(
                    "com.autonavi.amapautoclone",
                    "com.autonavi.amapauto.adapter.internal.AmapAutoService"
            ));

            amapBound = bindService(
                    intent,
                    amapConnection,
                    BIND_AUTO_CREATE
            );

            if (!amapBound) {
                amapText.setText("高德服务：绑定失败");
            }
        } catch (Exception e) {
            amapText.setText("高德连接异常：" + e.getMessage());
        }
    }

    private void getAmapSetter() {
        if (amapBinder == null) {
            amapText.setText("高德服务 Binder 不可用");
            return;
        }

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

        try {
            data.writeInterfaceToken(
                    "com.autonavi.amapauto.adapter.IAmapAutoService"
            );

            boolean result = amapBinder.transact(
                    3,
                    data,
                    reply,
                    0
            );

            if (!result) {
                amapText.setText("高德已连接，但获取 ISetter 失败");
                return;
            }

            reply.readException();
            setterBinder = reply.readStrongBinder();

            if (setterBinder != null) {
                String descriptor = setterBinder.getInterfaceDescriptor();
                amapText.setText(
                        "高德服务：已连接\n" +
                        "ISetter：获取成功\n" +
                        "接口：" + descriptor + "\n" +
                        "当前仅测试连接，未发送定位"
                );
            } else {
                amapText.setText(
                        "高德服务：已连接\nISetter：返回为空"
                );
            }

        } catch (Exception e) {
            setterBinder = null;
            amapText.setText(
                    "高德服务已连接\n获取 ISetter 异常：" +
                    e.getMessage()
            );
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void readVehicleLocation() {
        if (tspBinder == null) {
            return;
        }

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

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

            displayLocation(location);

            if (recording) {
                writeLocation(location);
            }

        } catch (Exception e) {
            statusText.setText(
                    "青干定位读取异常：" + e.getMessage()
            );
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void displayLocation(Location location) {
        String text =
                "纬度：" + location.getLatitude() + "\n" +
                "经度：" + location.getLongitude() + "\n" +
                "精度：" + location.getAccuracy() + " 米\n" +
                "速度：" + location.getSpeed() + " 米/秒\n" +
                "方向：" + location.getBearing() + "\n" +
                "来源：" + location.getProvider() + "\n" +
                "定位时间：" + location.getTime();

        locationText.setText(text);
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

            writer = new BufferedWriter(
                    new FileWriter(csvFile, false)
            );

            writer.write(
                    "system_time_ms,location_time_ms,latitude,longitude," +
                    "accuracy,has_accuracy,speed,has_speed,bearing," +
                    "has_bearing,altitude,has_altitude,provider," +
                    "distance_m,coordinate_change_interval_ms," +
                    "coordinate_changed"
            );

            writer.newLine();
            writer.flush();

            previousLat = 0;
            previousLon = 0;
            hasPreviousLocation = false;
            previousChangeTime = -1;

            recording = true;

            startButton.setText("正在记录");
            statusText.setText(
                    "青干定位服务：已连接\n记录文件：" +
                    csvFile.getAbsolutePath()
            );

        } catch (Exception e) {
            statusText.setText(
                    "开始记录失败：" + e.getMessage()
            );
        }
    }

    private void writeLocation(Location location) {
        if (writer == null) {
            return;
        }

        try {
            long systemTime = System.currentTimeMillis();
            long locationTime = location.getTime();

            double lat = location.getLatitude();
            double lon = location.getLongitude();

            boolean hasAccuracy = location.hasAccuracy();
            boolean hasSpeed = location.hasSpeed();
            boolean hasBearing = location.hasBearing();
            boolean hasAltitude = location.hasAltitude();

            float accuracy = location.getAccuracy();
            float speed = location.getSpeed();
            float bearing = location.getBearing();
            double altitude = location.getAltitude();

            double distance = 0;
            long changeInterval = -1;
            boolean changed = false;

            if (hasPreviousLocation) {
                float[] results = new float[1];

                Location.distanceBetween(
                        previousLat,
                        previousLon,
                        lat,
                        lon,
                        results
                );

                distance = results[0];

                if (lat != previousLat || lon != previousLon) {
                    changed = true;

                    if (previousChangeTime >= 0) {
                        changeInterval =
                                systemTime - previousChangeTime;
                    }

                    previousChangeTime = systemTime;
                }
            }

            previousLat = lat;
            previousLon = lon;
            hasPreviousLocation = true;

            String provider = location.getProvider();
            if (provider == null) {
                provider = "";
            }

            String line = String.format(
                    Locale.US,
                    "%d,%d,%.10f,%.10f,%.3f,%s,%.3f,%s,%.3f,%s,%.3f,%s,\"%s\",%.3f,%d,%s",
                    systemTime,
                    locationTime,
                    lat,
                    lon,
                    accuracy,
                    hasAccuracy,
                    speed,
                    hasSpeed,
                    bearing,
                    hasBearing,
                    altitude,
                    hasAltitude,
                    provider,
                    distance,
                    changeInterval,
                    changed
            );

            writer.write(line);
            writer.newLine();
            writer.flush();

        } catch (Exception e) {
            statusText.setText(
                    "写入记录失败：" + e.getMessage()
            );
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

            startButton.setText("开始记录");

            if (csvFile != null) {
                statusText.setText(
                        "记录已停止\n文件：" +
                        csvFile.getAbsolutePath()
                );
            } else {
                statusText.setText("记录已停止");
            }

        } catch (IOException e) {
            statusText.setText(
                    "停止记录异常：" + e.getMessage()
            );
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(pollTask);
        stopRecording();

        if (tspBound) {
            try {
                unbindService(tspConnection);
            } catch (Exception ignored) {
            }
        }

        if (amapBound) {
            try {
                unbindService(amapConnection);
            } catch (Exception ignored) {
            }
        }

        super.onDestroy();
    }
}
