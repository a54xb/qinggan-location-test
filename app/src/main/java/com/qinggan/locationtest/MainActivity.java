
package com.qinggan.locationtest;

import android.app.Activity;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Handler;
import android.os.Looper;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.location.Location;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView status;
    private IBinder tspBinder;
    private boolean bound = false;
    private boolean connected = false;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private static final String DESCRIPTOR =
            "com.pateo.tsp.ITSPService";

    private static final int TRANSACTION_GET_LOCATION = 0x25;

    private final Runnable autoReadTask = new Runnable() {
        @Override
        public void run() {
            if (connected) {
                readLocation();
                handler.postDelayed(this, 1000);
            }
        }
    };

    private final ServiceConnection connection =
            new ServiceConnection() {

        @Override
        public void onServiceConnected(
                ComponentName name, IBinder service) {

            tspBinder = service;
            connected = true;

            status.setText(
                    "TSP 服务连接成功！\n\n" +
                    "开始每秒自动读取原车定位……"
            );

            handler.removeCallbacks(autoReadTask);
            handler.post(autoReadTask);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            connected = false;
            tspBinder = null;
            handler.removeCallbacks(autoReadTask);
            status.setText("TSP 服务连接断开");
        }
    };

    private void readLocation() {

        if (!connected || tspBinder == null) {
            status.setText("请先连接 TSP 服务");
            return;
        }

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

        try {
            data.writeInterfaceToken(DESCRIPTOR);

            boolean result = tspBinder.transact(
                    TRANSACTION_GET_LOCATION,
                    data,
                    reply,
                    0
            );

            if (!result) {
                status.setText("服务不支持定位读取接口");
                return;
            }

            reply.readException();

            int hasLocation = reply.readInt();

            if (hasLocation == 0) {
                status.setText(
                        "TSP 接口调用成功，\n" +
                        "但当前没有定位数据。"
                );
                return;
            }

            Location location =
                    Location.CREATOR.createFromParcel(reply);

            if (location == null) {
                status.setText("定位数据为空");
                return;
            }

            status.setText(
                    "青干原车定位测试\n" +
                    "状态：已连接，自动刷新中\n\n" +
                    "纬度：" + location.getLatitude() + "\n" +
                    "经度：" + location.getLongitude() + "\n" +
                    "精度：" + location.getAccuracy() + " 米\n" +
                    "速度：" + location.getSpeed() + " 米/秒\n" +
                    "来源：" + location.getProvider() + "\n" +
                    "定位时间：" + location.getTime() + "\n\n" +
                    "刷新频率：约每秒一次"
            );

        } catch (Exception e) {

            status.setText(
                    "读取失败：\n" +
                    e.getClass().getName() + "\n" +
                    String.valueOf(e.getMessage())
            );

        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 24, 24, 24);

        status = new TextView(this);
        status.setTextSize(17);
        status.setText("青干 TSP 定位测试\n\n尚未连接");
        layout.addView(status);

        Button connectButton = new Button(this);
        connectButton.setText("连接原车 TSP 服务");
        layout.addView(connectButton);

        Button readButton = new Button(this);
        readButton.setText("重新读取定位");
        layout.addView(readButton);

        connectButton.setOnClickListener(v -> {

            if (bound) {
                status.setText("已经发起连接，请等待响应");
                return;
            }

            Intent intent = new Intent();
            intent.setComponent(new ComponentName(
                    "com.pateo.tsp.service",
                    "com.pateo.tsp.service.TSPService"
            ));

            try {
                bound = bindService(
                        intent,
                        connection,
                        Context.BIND_AUTO_CREATE
                );

                status.setText(bound
                        ? "连接请求已发出，等待响应……"
                        : "连接请求失败");

            } catch (Exception e) {
                status.setText(
                        "连接异常：\n" + e.toString()
                );
            }
        });

        readButton.setOnClickListener(v -> readLocation());

        setContentView(layout);
    }

    @Override
    protected void onDestroy() {

        handler.removeCallbacks(autoReadTask);

        if (bound) {
            unbindService(connection);
            bound = false;
        }

        super.onDestroy();
    }
}
