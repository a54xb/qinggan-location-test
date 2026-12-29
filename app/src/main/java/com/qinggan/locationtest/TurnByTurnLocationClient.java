package com.qinggan.locationtest;

import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.ComponentName;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

public class TurnByTurnLocationClient {

    private static final String SERVICE_DESCRIPTOR =
            "com.qinggan.turnbyturn.ITurnByTurnInfo";

    private static final String CALLBACK_DESCRIPTOR =
            "com.qinggan.turnbyturn.ITurnByTurnInfoCallback";

    private static final String SERVICE_PACKAGE =
            "com.qinggan.systemservice";

    private static final String SERVICE_ACTION =
            "android.intent.action.START_TURNBYTURN_SERVICE";

    private static final String SERVICE_CATEGORY =
            "android.intent.category.TurnByTurnInfo";

    private static final int TRANSACTION_REGISTER = 4;
    private static final int TRANSACTION_UNREGISTER = 5;

    private final Context context;
    private final Listener listener;

    private IBinder serviceBinder;
    private boolean bound;
    private boolean registered;

    private final String callbackId =
            "qinggan_location_test_3";

    public interface Listener {
        void onStatus(String message);

        void onLocation(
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
        );
    }

    public TurnByTurnLocationClient(
            Context context,
            Listener listener
    ) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public void connect() {
        if (bound) {
            status("原车 TurnByTurn 绑定请求已发出，等待 Binder");
            return;
        }

        try {
            Intent intent = new Intent(SERVICE_ACTION);
            intent.addCategory(SERVICE_CATEGORY);
            intent.setPackage(SERVICE_PACKAGE);

            bound = context.bindService(
                    intent,
                    connection,
                    Context.BIND_AUTO_CREATE
            );

            status(bound
                    ? "已请求原车 TurnByTurn 服务，等待 Binder"
                    : "原车 TurnByTurn 服务绑定请求失败");

        } catch (Exception e) {
            bound = false;
            status("原车定位连接异常：" + e);
        }
    }

    private final ServiceConnection connection =
            new ServiceConnection() {

        @Override
        public void onServiceConnected(
                ComponentName name,
                IBinder binder
        ) {
            serviceBinder = binder;

            if (binder == null) {
                status("原车服务回调成功，但 Binder 为空");
                return;
            }

            String descriptor;

            try {
                descriptor = binder.getInterfaceDescriptor();
            } catch (Exception e) {
                descriptor = "读取失败：" + e.getMessage();
            }

            status("已取得原车 Binder，接口：" + descriptor
                    + "；正在注册定位回调");

            registerCallback();
        }

        @Override
        public void onServiceDisconnected(
                ComponentName name
        ) {
            serviceBinder = null;
            registered = false;
            status("原车 TurnByTurn 服务已断开");
        }

        @Override
        public void onBindingDied(ComponentName name) {
            serviceBinder = null;
            registered = false;
            status("原车 TurnByTurn 绑定已失效");
        }

        @Override
        public void onNullBinding(ComponentName name) {
            serviceBinder = null;
            registered = false;
            status("原车 TurnByTurn 返回空绑定");
        }
    };

    private final Binder callback = new Binder() {

        {
            attachInterface(null, CALLBACK_DESCRIPTOR);
        }

        @Override
        protected boolean onTransact(
                int code,
                Parcel data,
                Parcel reply,
                int flags
        ) throws RemoteException {

            if (code == INTERFACE_TRANSACTION) {
                if (reply != null) {
                    reply.writeString(CALLBACK_DESCRIPTOR);
                }
                return true;
            }

            data.enforceInterface(CALLBACK_DESCRIPTOR);

            if (code == 1) {
                data.readInt();
                data.createIntArray();
                data.readString();
                data.readString();
                data.readString();
                data.readString();

                status("已收到原车导航信息回调");
                return true;
            }

            if (code == 2) {
                int present = data.readInt();

                if (present != 0) {
                    long timestamp = data.readLong();
                    int bearing = data.readInt();
                    int speed = data.readInt();

                    double longitude = data.readDouble();
                    double latitude = data.readDouble();
                    double rawLatitude = data.readDouble();
                    double rawLongitude = data.readDouble();

                    double altitude = data.readDouble();
                    float accuracy = data.readFloat();

                    String extra = data.readString();

                    if (listener != null) {
                        listener.onLocation(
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
                        );
                    }

                    status("已收到原车定位回调");
                }

                return true;
            }

            if (code == 3) {
                status("原车导航状态变化：" + data.readString());
                return true;
            }

            return super.onTransact(
                    code,
                    data,
                    reply,
                    flags
            );
        }
    };

    private void registerCallback() {
        IBinder binder = serviceBinder;

        if (binder == null || registered) {
            return;
        }

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();

        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            data.writeString(callbackId);
            data.writeStrongBinder(callback);

            boolean handled = binder.transact(
                    TRANSACTION_REGISTER,
                    data,
                    reply,
                    0
            );

            if (!handled) {
                status("Binder 未处理定位注册请求，transaction=4");
                return;
            }

            reply.readException();
            int resultCode = reply.readInt();

            registered = true;

            status("定位回调注册请求已返回，结果码："
                    + resultCode + "；等待实际定位数据");

        } catch (Exception e) {
            registered = false;
            status("原车定位回调注册异常：" + e);

        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    public void disconnect() {
        IBinder binder = serviceBinder;

        if (binder != null && registered) {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();

            try {
                data.writeInterfaceToken(SERVICE_DESCRIPTOR);
                data.writeString(callbackId);

                boolean handled = binder.transact(
                        TRANSACTION_UNREGISTER,
                        data,
                        reply,
                        0
                );

                if (handled) {
                    reply.readException();
                    reply.readInt();
                }

            } catch (Exception e) {
                status("注销定位回调异常：" + e);

            } finally {
                data.recycle();
                reply.recycle();
            }
        }

        registered = false;
        serviceBinder = null;

        if (bound) {
            try {
                context.unbindService(connection);
            } catch (Exception ignored) {
            }

            bound = false;
        }

        status("原车定位连接已关闭");
    }

    private void status(String message) {
        if (listener != null) {
            listener.onStatus(message);
        }
    }
}
