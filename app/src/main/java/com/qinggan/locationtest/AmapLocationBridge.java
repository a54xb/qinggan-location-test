package com.qinggan.locationtest;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;

import org.json.JSONObject;

public final class AmapLocationBridge {

    private static final String AMAP_PACKAGE = "com.autonavi.amapautoclone";
    private static final String AMAP_SERVICE =
            "com.autonavi.amapauto.adapter.internal.AmapAutoService";

    private static final String SERVICE_DESCRIPTOR =
            "com.autonavi.amapauto.adapter.IAmapAutoService";
    private static final String SETTER_DESCRIPTOR =
            "com.autonavi.amapauto.adapter.ISetter";

    // Verified from classes.dex: ISetter.c(int,String), Binder transaction 4.
    private static final int TRANSACTION_SET_STRING = 4;

    // Verified dispatch: 0x4000000F -> convertJson2LocGPSDataInfo.
    // 0x4000000D is a vehicle-motion channel, not the GPS Location channel.
    private static final int KEY_GPS_LOCATION = 0x4000000F;

    public interface Listener {
        void onStatus(String message);
    }

    private final Context context;
    private final Listener listener;

    private volatile IBinder setterBinder;
    private boolean bound;

    public AmapLocationBridge(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public void connect() {
        if (bound) return;

        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(AMAP_PACKAGE, AMAP_SERVICE));
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            status(bound
                    ? "高德定位接口：已请求绑定 AmapAutoService"
                    : "高德定位接口：AmapAutoService 绑定失败");
        } catch (Exception e) {
            bound = false;
            status("高德定位接口：绑定异常：" + e.getMessage());
        }
    }

    public boolean isReady() {
        IBinder binder = setterBinder;
        return binder != null && binder.isBinderAlive();
    }

    public void sendGpsLocation(
            double longitudeWgs84,
            double latitudeWgs84,
            long sourceTimestamp,
            double altitudeMeters,
            double speedMetersPerSecond,
            double bearingDegrees,
            double accuracyMeters
    ) throws Exception {

        IBinder binder = setterBinder;
        if (binder == null || !binder.isBinderAlive()) {
            throw new IllegalStateException("高德 ISetter 尚未连接");
        }

        JSONObject json = new JSONObject();
        json.put("lon", longitudeWgs84);
        json.put("lat", latitudeWgs84);
        json.put("time", sourceTimestamp);
        // Do not invent altitude: omit the field when the vehicle reports 0/unknown.\n        if (!Double.isNaN(altitudeMeters) && !Double.isInfinite(altitudeMeters)\n                && Math.abs(altitudeMeters) > 0.01) {\n            json.put("alt", altitudeMeters);\n        }
        json.put("speed", speedMetersPerSecond);
        json.put("bearing", bearingDegrees);
        json.put("accuracy", accuracyMeters);
        json.put("provider", "gps");

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

        try {
            data.writeInterfaceToken(SETTER_DESCRIPTOR);
            data.writeInt(KEY_GPS_LOCATION);
            data.writeString(json.toString());

            boolean handled = binder.transact(
                    TRANSACTION_SET_STRING,
                    data,
                    reply,
                    0
            );

            if (!handled) {
                throw new IllegalStateException("高德未处理 ISetter transaction=4");
            }

            reply.readException();

        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    public void disconnect() {
        setterBinder = null;
        if (bound) {
            try {
                context.unbindService(connection);
            } catch (Exception ignored) {
            }
            bound = false;
        }
    }

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (service == null) {
                setterBinder = null;
                status("高德定位接口：服务已连接，但 Binder 为空");
                return;
            }

            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(SERVICE_DESCRIPTOR);
                boolean handled = service.transact(3, data, reply, 0);
                if (!handled) {
                    setterBinder = null;
                    status("高德定位接口：获取 ISetter 失败，transaction=3 未处理");
                    return;
                }

                reply.readException();
                IBinder result = reply.readStrongBinder();
                if (result == null) {
                    setterBinder = null;
                    status("高德定位接口：ISetter 返回为空");
                    return;
                }

                String descriptor = result.getInterfaceDescriptor();
                if (!SETTER_DESCRIPTOR.equals(descriptor)) {
                    setterBinder = null;
                    status("高德定位接口：接口描述不匹配：" + descriptor);
                    return;
                }

                setterBinder = result;
                status("高德定位接口：ISetter 已就绪；GPS 通道 0x4000000F 已确认，默认不发送");

            } catch (Exception e) {
                setterBinder = null;
                status("高德定位接口：获取 ISetter 异常：" + e.getMessage());
            } finally {
                data.recycle();
                reply.recycle();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            setterBinder = null;
            status("高德定位接口：AmapAutoService 已断开");
        }
    };

    private void status(String message) {
        if (listener != null) listener.onStatus(message);
    }
}
