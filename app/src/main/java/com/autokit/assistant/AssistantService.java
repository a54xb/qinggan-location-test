package com.autokit.assistant;

import android.app.*;
import android.content.*;
import android.graphics.PixelFormat;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Locale;

public class AssistantService extends Service {
    public static final String ACTION_STATUS = "com.autokit.assistant.STATUS";
    public static final String ACTION_HIDE_BUBBLE = "com.autokit.assistant.HIDE_BUBBLE";
    public static final String ACTION_SHOW_BUBBLE = "com.autokit.assistant.SHOW_BUBBLE";
    public static final String ACTION_RESET_BUBBLE = "com.autokit.assistant.RESET_BUBBLE";
    public static final String ACTION_SET_ALPHA = "com.autokit.assistant.SET_ALPHA";
    public static final String EXTRA_ALPHA = "alpha";
    private static final int NOTIFICATION_ID = 7002;
    private static final int BUBBLE_DP = 128; // 原 V0.2.1 的 64dp 尺寸放大一倍
    private static final String PREFS = "ui";
    private static final String KEY_ALPHA = "alpha_percent";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TurnByTurnLocationClient client;
    private WindowManager windowManager;
    private TextView bubble;
    private WindowManager.LayoutParams bubbleParams;
    private BufferedWriter writer;
    private long lastFixElapsed;
    private boolean gotFix;
    private String currentState = "正在连接原车定位服务";
    private double lastLat, lastLon;
    private int lastSpeed, lastBearing;
    private float lastAccuracy;

    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (gotFix) {
                long age = SystemClock.elapsedRealtime() - lastFixElapsed;
                if (age > 5000) setState("定位中断：超过5秒未收到新数据");
                else if (age > 3000) setState("定位更新变慢：超过3秒未收到新数据");
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        startForeground(NOTIFICATION_ID, makeNotification("正在连接原车青干定位服务"));
        openLog();
        client = new TurnByTurnLocationClient(getApplicationContext(), new TurnByTurnLocationClient.Listener() {
            @Override public void onStatus(String message) { handler.post(() -> setState(message)); }
            @Override public void onLocation(long timestamp, int bearing, int speed,
                    double longitude, double latitude, double rawLatitude, double rawLongitude,
                    double altitude, float accuracy, String extra) {
                handler.post(() -> acceptLocation(timestamp, bearing, speed, longitude, latitude,
                        rawLatitude, rawLongitude, altitude, accuracy, extra));
            }
        });
        client.connect();
        windowManager = (WindowManager)getSystemService(WINDOW_SERVICE);
        showBubbleIfAllowed();
        handler.postDelayed(watchdog, 1000);
        log("service_started");
    }

    private Notification makeNotification(String text) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("carplay_assistant", "CarPlay 辅助工具", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= 0x04000000;
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "carplay_assistant") : new Notification.Builder(this);
        return b.setContentTitle("CarPlay 辅助工具").setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentIntent(pi).setOngoing(true).build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIFICATION_ID, makeNotification(text));
    }

    private void acceptLocation(long timestamp, int bearing, int speed, double longitude, double latitude,
            double rawLatitude, double rawLongitude, double altitude, float accuracy, String extra) {
        gotFix = true;
        lastFixElapsed = SystemClock.elapsedRealtime();
        lastLat = latitude; lastLon = longitude; lastSpeed = speed; lastBearing = bearing; lastAccuracy = accuracy;
        setState("原车定位数据接收中");
        String line = String.format(Locale.US,
                "%d,%d,%.10f,%.10f,%.10f,%.10f,%.6f,%d,%d,%.6f,%s",
                System.currentTimeMillis(), timestamp, latitude, longitude, rawLongitude, rawLatitude,
                accuracy, speed, bearing, altitude, quote(extra == null ? "" : extra));
        try { if (writer != null) { writer.write(line); writer.newLine(); writer.flush(); } }
        catch (Exception e) { setState("定位记录写入失败：" + e.getMessage()); }
        Intent i = new Intent(ACTION_STATUS);
        i.setPackage(getPackageName());
        i.putExtra("state", currentState);
        i.putExtra("latitude", latitude); i.putExtra("longitude", longitude);
        i.putExtra("speed_raw", speed); i.putExtra("bearing_raw", bearing);
        i.putExtra("accuracy_raw", accuracy); i.putExtra("fresh", true);
        sendBroadcast(i);
        updateNotification("青干定位已接收 · 速度原始值 " + speed + " · 方向 " + bearing + "°");
        log("fix," + timestamp + "," + latitude + "," + longitude + "," + speed + "," + bearing);
    }

    private String quote(String s) { return "\"" + s.replace("\"", "\"\"") + "\""; }

    private void openLog() {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) dir = getFilesDir();
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "carplay_assistant_location.csv");
            boolean header = !f.exists() || f.length() == 0;
            writer = new BufferedWriter(new FileWriter(f, true));
            if (header) {
                writer.write("system_receive_time_ms,source_timestamp_raw,latitude,longitude,raw_longitude,raw_latitude,accuracy_raw,speed_raw,bearing_raw,altitude_raw,guide_state");
                writer.newLine(); writer.flush();
            }
        } catch (Exception e) { setState("无法创建定位记录：" + e.getMessage()); }
    }

    private void log(String s) {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) dir = getFilesDir();
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "assistant_events.log");
            FileWriter w = new FileWriter(f, true);
            w.write(System.currentTimeMillis() + "," + s + "\n");
            w.close();
        } catch (Exception ignored) {}
    }

    private void setState(String s) {
        currentState = s;
        Intent i = new Intent(ACTION_STATUS);
        i.setPackage(getPackageName());
        i.putExtra("state", s);
        i.putExtra("latitude", lastLat); i.putExtra("longitude", lastLon);
        i.putExtra("speed_raw", lastSpeed); i.putExtra("bearing_raw", lastBearing);
        i.putExtra("accuracy_raw", lastAccuracy); i.putExtra("fresh", gotFix && SystemClock.elapsedRealtime()-lastFixElapsed <= 5000);
        sendBroadcast(i);
        updateNotification(s);
        if (bubble != null && gotFix) bubble.setText("CP");
    }

    private int alphaPercent() {
        return getSharedPreferences(PREFS, 0).getInt(KEY_ALPHA, 60);
    }

    private void showBubbleIfAllowed() {
        if (bubble != null) return;
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            setState("后台定位服务已启动；请授予悬浮窗权限以显示悬浮按钮");
            return;
        }
        try {
            bubble = new TextView(this);
            bubble.setText("CP");
            bubble.setTextSize(30);
            bubble.setTypeface(null, android.graphics.Typeface.BOLD);
            bubble.setTextColor(0xffffffff);
            bubble.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
            shape.setColor(0xff1565c0);
            shape.setCornerRadius(dp(BUBBLE_DP));
            bubble.setBackground(shape);
            bubble.setAlpha(alphaPercent() / 100f);
            int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
            int w = getResources().getDisplayMetrics().widthPixels;
            int h = getResources().getDisplayMetrics().heightPixels;
            bubbleParams = new WindowManager.LayoutParams(dp(BUBBLE_DP), dp(BUBBLE_DP), type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            bubbleParams.gravity = Gravity.TOP | Gravity.LEFT;
            bubbleParams.x = getSharedPreferences(PREFS, 0).getInt("x", dp(12));
            bubbleParams.y = getSharedPreferences(PREFS, 0).getInt("y", dp(110));
            clampPosition(w, h);
            bubble.setOnTouchListener(new View.OnTouchListener() {
                float sx, sy;
                int ox, oy;
                boolean moved;
                @Override public boolean onTouch(View v, MotionEvent e) {
                    if (e.getAction() == MotionEvent.ACTION_DOWN) {
                        sx = e.getRawX(); sy = e.getRawY();
                        ox = bubbleParams.x; oy = bubbleParams.y; moved = false;
                        bubble.setAlpha(1f);
                        return true;
                    }
                    if (e.getAction() == MotionEvent.ACTION_MOVE) {
                        float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                        if (Math.sqrt(dx*dx + dy*dy) > dp(8)) moved = true;
                        if (moved) {
                            bubbleParams.x = ox + (int)dx;
                            bubbleParams.y = oy + (int)dy;
                            clampPosition(getResources().getDisplayMetrics().widthPixels,
                                    getResources().getDisplayMetrics().heightPixels);
                            try { windowManager.updateViewLayout(bubble, bubbleParams); } catch (Exception ignored) {}
                        }
                        return true;
                    }
                    if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                        bubble.setAlpha(alphaPercent() / 100f);
                        if (moved) {
                            getSharedPreferences(PREFS, 0).edit().putInt("x", bubbleParams.x).putInt("y", bubbleParams.y).apply();
                        } else if (e.getAction() == MotionEvent.ACTION_UP) {
                            Intent open = new Intent(AssistantService.this, MainActivity.class);
                            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                            startActivity(open);
                        }
                        return true;
                    }
                    return true;
                }
            });
            windowManager.addView(bubble, bubbleParams);
        } catch (Exception e) {
            bubble = null;
            log("overlay_error," + e);
        }
    }

    private void clampPosition(int width, int height) {
        if (bubbleParams == null) return;
        int maxX = Math.max(0, width - dp(BUBBLE_DP));
        int maxY = Math.max(0, height - dp(BUBBLE_DP));
        bubbleParams.x = Math.max(0, Math.min(bubbleParams.x, maxX));
        bubbleParams.y = Math.max(0, Math.min(bubbleParams.y, maxY));
    }

    private int dp(int n) { return (int)(n*getResources().getDisplayMetrics().density+.5f); }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            if (ACTION_HIDE_BUBBLE.equals(action)) {
                removeBubble();
                setState("定位监测继续运行；悬浮按钮已隐藏");
            } else if (ACTION_SHOW_BUBBLE.equals(action)) {
                showBubbleIfAllowed();
            } else if (ACTION_RESET_BUBBLE.equals(action)) {
                getSharedPreferences(PREFS, 0).edit().remove("x").remove("y").apply();
                removeBubble();
                showBubbleIfAllowed();
            } else if (ACTION_SET_ALPHA.equals(action)) {
                int value = Math.max(60, Math.min(80, intent.getIntExtra(EXTRA_ALPHA, 60)));
                getSharedPreferences(PREFS, 0).edit().putInt(KEY_ALPHA, value).apply();
                if (bubble != null) bubble.setAlpha(value / 100f);
            }
        }
        return START_STICKY;
    }

    private void removeBubble() {
        try { if (bubble != null && windowManager != null) windowManager.removeView(bubble); }
        catch (Exception ignored) {}
        bubble = null;
        bubbleParams = null;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(watchdog);
        if (client != null) { client.disconnect(); client = null; }
        try { if (writer != null) { writer.flush(); writer.close(); } } catch(Exception ignored) {}
        removeBubble();
        log("service_stopped");
        stopForeground(true);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
