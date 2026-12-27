
package com.qinggan.locationtest;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView tspResult;
    private TextView amapResult;

    private Handler handler = new Handler();
    private IBinder tspBinder;
    private IBinder amapBinder;

    private boolean tspBound = false;
    private boolean amapBound = false;

    private final String TSP_DESCRIPTOR =
            "com.pateo.tsp.ITSPService";

    private final Runnable autoReadTask = new Runnable() {
        @Override
        public void run() {
            if (tspBinder != null && tspBinder.isBinderAlive()) {
                readLocation();
                handler.postDelayed(this, 1000);
            }
        }
    };

    private final ServiceConnection tspConnection =
            new ServiceConnection() {
        @Override
        public void onServiceConnected(
                ComponentName name, IBinder service) {
            tspBinder = service;
            tspResult.setText("青干原车定位已连接！\n正在读取位置……");
            handler.removeCallbacks(autoReadTask);
            handler.post(autoReadTask);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            tspBinder = null;
            handler.removeCallbacks(autoReadTask);
            tspResult.setText("青干定位服务断开。");
        }
    };

    private final ServiceConnection amapConnection =
            new ServiceConnection() {
        @Override
        public void onServiceConnected(
                ComponentName name, IBinder service) {
            amapBinder = service;

            try {
                String descriptor =
                        service.getInterfaceDescriptor();

                amapResult.setText(
                        "高德服务：已连接\n\n" +
                        "组件：\n" + name.flattenToShortString() +
                        "\n\nBinder 接口：\n" +
                        (descriptor == null ? "未提供" : descriptor) +
                        "\n\n当前仅确认服务连接，" +
                        "尚未确认支持外部定位输入。"
                );
            } catch (RemoteException e) {
                amapResult.setText(
                        "高德服务：已连接\n" +
                        "读取接口描述失败：\n" + e.toString()
                );
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            amapBinder = null;
            amapResult.setText("高德服务：连接断开。");
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 24, 24, 24);

        TextView title = new TextView(this);
        title.setTextSize(20);
        title.setText("青干原车定位 + 高德服务检测");
        layout.addView(title);

        Button tspButton = new Button(this);
        tspButton.setText("连接并读取青干原车定位");
        layout.addView(tspButton);

        tspResult = new TextView(this);
        tspResult.setTextSize(16);
        tspResult.setText("青干定位：尚未连接");
        layout.addView(tspResult);

        Button amapButton = new Button(this);
        amapButton.setText("连接高德 AIDL 服务");
        layout.addView(amapButton);

        amapResult = new TextView(this);
        amapResult.setTextSize(16);
        amapResult.setText("高德服务：尚未连接");
        layout.addView(amapResult);

        setContentView(layout);

        tspButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connectTsp();
            }
        });

        amapButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connectAmap();
            }
        });
    }

    private void connectTsp() {
        if (tspBound) {
            tspResult.setText("青干定位连接请求已经发出。");
            return;
        }

        Intent intent = new Intent();
        intent.setComponent(new ComponentName(
                "com.pateo.tsp.service",
                "com.pateo.tsp.service.TSPService"
        ));

        try {
            tspBound = bindService(
                    intent, tspConnection, Context.BIND_AUTO_CREATE);

            if (!tspBound) {
                tspResult.setText("青干定位连接请求失败。");
            } else {
                tspResult.setText("正在连接青干定位……");
            }
        } catch (Exception e) {
            tspResult.setText("青干连接异常：\n" + e.toString());
        }
    }

    private void connectAmap() {
        if (amapBound) {
            amapResult.setText("高德连接请求已经发出，等待服务响应。");
            return;
        }

        Intent intent = new Intent(
                "com.autonavi.amapauto.aidl");

        intent.setComponent(new ComponentName(
                "com.autonavi.amapautoclone",
                "com.autonavi.amapauto.adapter.internal.AmapAutoService"
        ));

        try {
            amapBound = bindService(
                    intent, amapConnection, Context.BIND_AUTO_CREATE);

            if (!amapBound) {
                amapResult.setText("系统没有找到可绑定的高德服务。");
            } else {
                amapResult.setText("已发出高德连接请求，等待响应……");
            }
        } catch (Exception e) {
            amapResult.setText("高德连接失败：\n" + e.toString());
        }
    }

    private void readLocation() {
        if (tspBinder == null) return;

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

        try {
            data.writeInterfaceToken(TSP_DESCRIPTOR);

            boolean ok = tspBinder.transact(0x25, data, reply, 0);

            if (!ok) {
                tspResult.setText("青干定位读取失败：事务不受支持。");
                return;
            }

            reply.readException();

            int hasLocation = reply.readInt();

            if (hasLocation == 0) {
                tspResult.setText("青干服务已连接，但暂时没有定位数据。");
                return;
            }

            Location location =
                    Location.CREATOR.createFromParcel(reply);

            if (location == null) {
                tspResult.setText("读取到的定位为空。");
                return;
            }

            tspResult.setText(
                    "青干原车定位读取成功！\n\n" +
                    "纬度：" + location.getLatitude() +
                    "\n经度：" + location.getLongitude() +
                    "\n是否有精度：" + location.hasAccuracy() +
                    "\n精度：" + location.getAccuracy() + " 米" +
                    "\n是否有速度：" + location.hasSpeed() +
                    "\n速度：" + location.getSpeed() + " 米/秒" +
                    "\n是否有方向：" + location.hasBearing() +
                    "\n方向：" + location.getBearing() +
                    "\n来源：" + location.getProvider() +
                    "\n时间：" + location.getTime()
            );

        } catch (Exception e) {
            tspResult.setText("读取青干定位出错：\n" + e.toString());
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(autoReadTask);

        if (tspBound) {
            unbindService(tspConnection);
            tspBound = false;
        }

        if (amapBound) {
            unbindService(amapConnection);
            amapBound = false;
        }

        super.onDestroy();
    }
}
