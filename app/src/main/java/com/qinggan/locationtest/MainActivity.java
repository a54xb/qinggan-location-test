package com.qinggan.locationtest;

import android.app.Activity;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.content.Intent;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.provider.Settings;
import android.net.Uri;
import android.view.View;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ScrollView;
import android.graphics.Color;

import java.util.Locale;

public class MainActivity extends Activity {

    private static final String VERSION_TEXT = "V1.4.6 | 双向悬浮切换与启动自动记录";

    private TextView statusText;
    private TextView amapText;
    private TextView locationText;
    private TextView recordText;
    private TextView recordStateText;

    private IBinder amapBinder;
    private IBinder setterBinder;
    private boolean amapBound = false;
    private boolean receiverRegistered = false;
    private boolean shuttingDown = false;

    private Button startButton;
    private Button stopButton;
    private Button exitButton;
    private Button sendAmapOnceButton;
    private Button startAmapButton;
    private Button stopAmapButton;

    private final BroadcastReceiver locationReceiver =
            new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;

            String action = intent.getAction();

            if ("com.qinggan.locationtest.SERVICE_STATUS"
                    .equals(action)) {

                String message =
                        intent.getStringExtra("message");

                if (message != null) {
                    if (message.startsWith("高德：") || message.startsWith("高德定位接口：")) {
                        amapText.setText(message);
                    } else {
                        statusText.setText(message);
                    }

                    if (message.startsWith("开始记录")) {
                        recordStateText.setText("记录状态：正在记录");
                        recordText.setText("记录文件：" +
                                message.substring("开始记录：".length()));

                    } else if (message.contains("记录已停止")) {
                        recordStateText.setText("记录状态：已停止");
                    }
                }
            }

            if (LocationService.ACTION_LOCATION_UPDATE.equals(action)) {

                double lat = intent.getDoubleExtra("latitude", 0);
                double lon = intent.getDoubleExtra("longitude", 0);
                double rawLon = intent.getDoubleExtra("raw_longitude", 0);
                double rawLat = intent.getDoubleExtra("raw_latitude", 0);
                float accuracy = intent.getFloatExtra("accuracy_raw", 0);
                int speed = intent.getIntExtra("speed_raw", 0);
                int bearing = intent.getIntExtra("bearing_raw", 0);
                double altitude = intent.getDoubleExtra("altitude_raw", 0);
                String guideState = intent.getStringExtra("guide_state");
                long timestamp = intent.getLongExtra("location_time_raw", 0);

                locationText.setText(String.format(
                        Locale.US,
                        "原车定位回调已收到\n纬度：%.10f\n经度：%.10f\n原始经度：%.10f\n原始纬度：%.10f\n精度原始值：%.3f\n速度原始值：%d\n方向原始值：%d\n海拔原始值：%.3f\n原车时间戳：%d\n导航状态：%s\n以上单位暂不换算",
                        lat, lon, rawLon, rawLat, accuracy, speed, bearing,
                        altitude, timestamp, guideState == null ? "" : guideState
                ));
            }
        }
    };

    private final ServiceConnection amapConnection =
            new ServiceConnection() {

        @Override
        public void onServiceConnected(
                ComponentName name, IBinder service) {

            amapBinder = service;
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
        registerLocationReceiver();
        bindAmapService();

        Intent serviceIntent =
                new Intent(this, LocationService.class);

        startService(serviceIntent);
    }

    @Override protected void onResume() {
        super.onResume();
        sendMiddleForegroundState(true);
        if (android.os.Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)) {
            sendServiceAction(LocationService.ACTION_SHOW_FLOATING);
        }
    }

    @Override protected void onPause() {
        if (!shuttingDown) sendMiddleForegroundState(false);
        super.onPause();
    }

    private void sendMiddleForegroundState(boolean foreground) {
        Intent intent = new Intent(this, LocationService.class);
        intent.setAction(LocationService.ACTION_MIDDLE_FOREGROUND);
        intent.putExtra("middle_foreground", foreground);
        startService(intent);
    }

    private void requestFloatingPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivityForResult(intent, 146);
            } catch (Exception e) {
                statusText.setText("车机未提供悬浮窗授权页面，请在系统设置中允许本 APP 显示在其他应用上层");
            }
        } else {
            sendServiceAction(LocationService.ACTION_SHOW_FLOATING);
            statusText.setText("悬浮切换按钮已开启");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 146) {
            if (android.os.Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)) {
                sendServiceAction(LocationService.ACTION_SHOW_FLOATING);
                statusText.setText("悬浮切换按钮已开启；定位记录仍在后台自动运行");
            } else {
                statusText.setText("尚未获得悬浮窗权限；自动记录和高德定位服务不受影响");
            }
        }
    }

    private void createInterface() {

        ScrollView scroll = new ScrollView(this);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 24, 24, 16);
        layout.setBackgroundColor(Color.WHITE);

        statusText = new TextView(this);
        statusText.setTextColor(Color.BLACK);
        statusText.setTextSize(18);
        statusText.setText("后台定位服务：正在启动");
        layout.addView(statusText);

        amapText = new TextView(this);
        amapText.setTextColor(Color.BLACK);
        amapText.setTextSize(18);
        amapText.setText("高德服务：正在连接");
        layout.addView(amapText);

        locationText = new TextView(this);
        locationText.setTextColor(Color.BLACK);
        locationText.setTextSize(16);
        locationText.setText("正在等待原车定位数据...");
        layout.addView(locationText);

        recordStateText = new TextView(this);
        recordStateText.setTextColor(Color.BLACK);
        recordStateText.setTextSize(18);
        recordStateText.setText("记录状态：启动后自动记录");
        layout.addView(recordStateText);

        recordText = new TextView(this);
        recordText.setTextColor(Color.DKGRAY);
        recordText.setTextSize(14);
        recordText.setText("记录文件：启动后自动创建并追加");
        layout.addView(recordText);

        TextView amapHint = new TextView(this);
        amapHint.setTextColor(Color.DKGRAY);
        amapHint.setTextSize(14);
        amapHint.setText("随车模式：后台自动记录原车定位并持续对接高德；定位超时自动暂停，恢复后自动继续。");
        layout.addView(amapHint);

        Button openGaodeButton = new Button(this);
        openGaodeButton.setText("打开 / 切回高德地图");
        layout.addView(openGaodeButton);
        openGaodeButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (AmapAppLauncher.open(MainActivity.this)) {
                    statusText.setText("已请求打开高德地图；中介定位服务继续在后台运行");
                }
            }
        });

        Button floatingButton = new Button(this);
        floatingButton.setText("开启 / 重新显示双向悬浮切换按钮");
        layout.addView(floatingButton);
        floatingButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestFloatingPermission(); }
        });

        sendAmapOnceButton = new Button(this);
        sendAmapOnceButton.setText("单次发送当前原始定位到高德");
        layout.addView(sendAmapOnceButton);

        startAmapButton = new Button(this);
        startAmapButton.setText("开始持续向高德发送定位");
        layout.addView(startAmapButton);

        stopAmapButton = new Button(this);
        stopAmapButton.setText("停止向高德发送定位");
        layout.addView(stopAmapButton);

        exitButton = new Button(this);
        exitButton.setText("退出程序");
        layout.addView(exitButton);

        TextView versionText = new TextView(this);
        versionText.setText(VERSION_TEXT);
        versionText.setTextColor(Color.GRAY);
        versionText.setTextSize(12);
        versionText.setGravity(Gravity.RIGHT);
        versionText.setPadding(0, 12, 4, 4);
        layout.addView(versionText);

        sendAmapOnceButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendServiceAction(LocationService.ACTION_SEND_AMAP_ONCE);
                amapText.setText("高德：正在提交一条原车原始定位...");
            }
        });

        startAmapButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendServiceAction(LocationService.ACTION_START_AMAP_SENDING);
                amapText.setText("高德：持续定位发送正在启动...");
            }
        });

        stopAmapButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendServiceAction(LocationService.ACTION_STOP_AMAP_SENDING);
                amapText.setText("高德：正在停止持续定位发送...");
            }
        });

        exitButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shuttingDown = true;
                sendServiceAction(
                        LocationService.ACTION_STOP_SERVICE
                );

                finish();
            }
        });

        scroll.addView(layout);
        setContentView(scroll);
    }

    private void registerLocationReceiver() {

        IntentFilter filter = new IntentFilter();

        filter.addAction(
                LocationService.ACTION_LOCATION_UPDATE
        );

        filter.addAction(
                "com.qinggan.locationtest.SERVICE_STATUS"
        );

        registerReceiver(locationReceiver, filter);
        receiverRegistered = true;
    }

    private void sendServiceAction(String action) {

        Intent intent = new Intent(this, LocationService.class);
        intent.setAction(action);

        startService(intent);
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
            amapText.setText(
                    "高德连接异常：" + e.getMessage()
            );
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
                amapText.setText(
                        "高德已连接，但获取 ISetter 失败"
                );
                return;
            }

            reply.readException();
            setterBinder = reply.readStrongBinder();

            if (setterBinder != null) {

                String descriptor =
                        setterBinder.getInterfaceDescriptor();

                amapText.setText(
                        "高德服务：已连接\n" +
                        "ISetter：获取成功\n" +
                        "接口：" + descriptor + "\n" +
                        "自动模式：收到新鲜原车定位后持续提交"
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

    @Override
    protected void onDestroy() {

        if (receiverRegistered) {
            try {
                unregisterReceiver(locationReceiver);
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
