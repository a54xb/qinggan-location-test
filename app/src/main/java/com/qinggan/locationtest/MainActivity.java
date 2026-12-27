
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

    private TextView result;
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
            result.setText("青干原车定位已连接！\n正在读取位置……");
            handler.removeCallbacks(autoReadTask);
            handler.post(autoReadTask);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            tspBinder = null;
            handler.removeCallbacks(autoReadTask);
            result.setText("青干定位服务断开。");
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

                result.setText(
                        "高德服务连接成功！\n\n" +
                        "组件：" + name.flattenToShortString() +
                        "\n\nBinder 接口：\n" + descriptor +
                        "\n\n注意：目前只确认连接成功，" +
                        "还没有确认它能接收外部定位。"
                );
            } catch (RemoteException e) {
                result.setText(
                        "高德已连接，但读取接口描述失败：\n" +
                        e.toString()
                );
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            amapBinder = null;
            result.setText("高德服务连接断开。");
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 24, 24, 24);

        result = new TextView(this);
        result.setTextSize(17);
        result.setText("青干原车定位 + 高德服务连接检测");
        layout.addView(result);

        Button tspButton = new Button(this);
        tspButton.setText("连接并读取青干原车定位");
        layout.addView(tspButton);

        Button amapButton = new Button(this);
        amapButton.setText("连接高德 AIDL 服务");
        layout.addView(amapButton);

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
            result.setText("青干定位已经连接。");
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
                result.setText("青干定位连接请求失败。");
            } else {
                result.setText("正在连接青干定位……");
            }
        } catch (Exception e) {
            result.setText("青干连接异常：\n" + e.toString());
        }
    }

    private void connectAmap() {
        if (amapBound) {
            result.setText("高德连接请求已经发出。");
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
                result.setText("系统没有找到可绑定的高德服务。");
            } else {
                result.setText("已发出高德连接请求，等待响应……");
            }
        } catch (Exception e) {
            result.setText(
                    "高德连接失败：\n" + e.toString()
            );
        }
    }

    private void readLocation() {
        if (tspBinder == null) return;

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

        try {
            data.writeInterfaceToken(TSP_DESCRIPTOR);

            boolean ok = tspBinder.transact(
                    0x25, data, reply, 0);

            if (!ok) {
                result.setText("青干定位读取失败：事务不受支持。");
                return;
            }

            reply.readException();

            int hasLocation = reply.readInt();

            if (hasLocation == 0) {
                result.setText("青干服务已连接，但暂时没有定位数据。");
                return;
            }

            Location location =
                    Location.CREATOR.createFromParcel(reply);

            if (location == null) {
                result.setText("读取到的定位为空。");
                return;
            }

            result.setText(
                    "青干原车定位读取成功！\n\n" +
                    "纬度：" + location.getLatitude() +
                    "\n经度：" + location.getLongitude() +
                    "\n精度：" + location.getAccuracy() + " 米" +
                    "\n速度：" + location.getSpeed() + " 米/秒" +
                    "\n来源：" + location.getProvider() +
                    "\n时间：" + location.getTime() +
                    "\n\n高德连接状态：" +
                    (amapBinder != null &&
                    amapBinder.isBinderAlive()
                    ? "已连接" : "未连接")
            );

        } catch (Exception e) {
            result.setText(
                    "读取青干定位出错：\n" + e.toString()
            );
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
