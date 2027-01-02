package cn.manstep.phonemirrorBox.gnss;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

public final class TurnByTurnLocationClient {
    private static final String SERVICE_DESCRIPTOR = "com.qinggan.turnbyturn.ITurnByTurnInfo";
    private static final String CALLBACK_DESCRIPTOR = "com.qinggan.turnbyturn.ITurnByTurnInfoCallback";
    private static final String SERVICE_PACKAGE = "com.qinggan.systemservice";
    private static final String SERVICE_ACTION = "android.intent.action.START_TURNBYTURN_SERVICE";
    private static final String SERVICE_CATEGORY = "android.intent.category.TurnByTurnInfo";
    private static final int TRANSACTION_REGISTER = 4;
    private static final int TRANSACTION_UNREGISTER = 5;

    public interface Listener {
        void onStatus(String message);
        void onLocation(long timestamp, int bearing, int speed,
                double longitude, double latitude,
                double rawLatitude, double rawLongitude,
                double altitude, float accuracy, String extra);
    }

    private final Context context;
    private final Listener listener;
    private IBinder serviceBinder;
    private boolean bound;
    private boolean registrationRequested;
    private final String callbackId = "autokit_gnss_bridge_v1";

    public TurnByTurnLocationClient(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public void connect() {
        if (bound) return;
        try {
            Intent intent = new Intent(SERVICE_ACTION);
            intent.addCategory(SERVICE_CATEGORY);
            intent.setPackage(SERVICE_PACKAGE);
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            status(bound ? "青干 Binder 绑定请求已发出" : "青干 Binder 绑定请求失败");
        } catch (Exception e) {
            bound = false;
            status("青干定位连接异常：" + e);
        }
    }

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            serviceBinder = binder;
            if (binder == null) {
                status("青干服务 Binder 为空");
                return;
            }
            try {
                status("已取得青干 Binder：" + binder.getInterfaceDescriptor());
            } catch (Exception e) {
                status("已取得青干 Binder，准备注册回调");
            }
            registerCallback();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            serviceBinder = null;
            registrationRequested = false;
            status("青干 TurnByTurn 服务已断开");
        }
    };

    private final Binder callback = new Binder() {
        {
            attachInterface(null, CALLBACK_DESCRIPTOR);
        }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == IBinder.INTERFACE_TRANSACTION) {
                if (reply != null) reply.writeString(CALLBACK_DESCRIPTOR);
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
                status("收到原车导航状态回调");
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
                    double rawLongitude = data.readDouble();
                    double rawLatitude = data.readDouble();
                    double altitude = data.readDouble();
                    float accuracy = data.readFloat();
                    String extra = data.readString();
                    if (listener != null) {
                        listener.onLocation(timestamp, bearing, speed, longitude, latitude,
                                rawLatitude, rawLongitude, altitude, accuracy, extra);
                    }
                }
                return true;
            }
            if (code == 3) {
                status("原车导航状态变化：" + data.readString());
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    private void registerCallback() {
        IBinder binder = serviceBinder;
        if (binder == null || registrationRequested) return;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            data.writeString(callbackId);
            data.writeStrongBinder(callback);
            boolean handled = binder.transact(TRANSACTION_REGISTER, data, reply, 0);
            if (!handled) {
                status("青干 Binder 未处理定位注册请求");
                return;
            }
            reply.readException();
            int resultCode = reply.readInt();
            registrationRequested = true;
            status("青干定位回调注册返回：" + resultCode + "，等待实际数据");
        } catch (Exception e) {
            registrationRequested = false;
            status("青干定位回调注册异常：" + e);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    public void disconnect() {
        IBinder binder = serviceBinder;
        if (binder != null && registrationRequested) {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(SERVICE_DESCRIPTOR);
                data.writeString(callbackId);
                if (binder.transact(TRANSACTION_UNREGISTER, data, reply, 0)) {
                    reply.readException();
                    reply.readInt();
                }
            } catch (Exception e) {
                status("注销青干定位回调异常：" + e);
            } finally {
                data.recycle();
                reply.recycle();
            }
        }
        registrationRequested = false;
        serviceBinder = null;
        if (bound) {
            try {
                context.unbindService(connection);
            } catch (Exception ignored) {
            }
            bound = false;
        }
    }

    private void status(String message) {
        if (listener != null) listener.onStatus(message);
    }
}
