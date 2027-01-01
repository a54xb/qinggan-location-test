package com.autokit.assistant;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public class MainActivity extends Activity {
    private TextView status, details, alphaLabel;
    private BroadcastReceiver receiver;
    private int dp(int n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        setContentView(box);

        TextView title = new TextView(this);
        title.setText("CarPlay 辅助工具");
        title.setTextSize(25);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(title);

        status = new TextView(this);
        status.setTextSize(19);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(24), 0, dp(12));
        status.setText("正在连接原车定位服务…");
        box.addView(status);

        details = new TextView(this);
        details.setTextSize(17);
        details.setGravity(Gravity.CENTER);
        details.setPadding(0, dp(8), 0, dp(20));
        details.setText("定位监测与后台记录自动运行");
        box.addView(details);

        TextView alphaTitle = new TextView(this);
        alphaTitle.setText("悬浮按钮透明度");
        alphaTitle.setTextSize(17);
        box.addView(alphaTitle);

        alphaLabel = new TextView(this);
        alphaLabel.setTextSize(16);
        box.addView(alphaLabel);

        SeekBar alpha = new SeekBar(this);
        alpha.setMax(30);
        int saved = getSharedPreferences("ui", 0).getInt("alpha_percent", 40);
        saved = Math.max(40, Math.min(70, saved));
        alpha.setProgress(saved - 40);
        alphaLabel.setText("闲置 " + saved + "% · 按下时 100%");
        box.addView(alpha);
        alpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int value = 40 + progress;
                alphaLabel.setText("闲置 " + value + "% · 按下时 100%");
                getSharedPreferences("ui", 0).edit().putInt("alpha_percent", value).apply();
                Intent i = new Intent(MainActivity.this, AssistantService.class);
                i.setAction(AssistantService.ACTION_SET_ALPHA);
                i.putExtra(AssistantService.EXTRA_ALPHA, value);
                startServiceCompat(i);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        TextView hint = new TextView(this);
        hint.setText("点击悬浮按钮：切换 CarPlay / 辅助工具");
        hint.setTextSize(16);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(22), 0, 0);
        box.addView(hint);

        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String s = i.getStringExtra("state");
                if (s != null) status.setText(s);
                if (i.hasExtra("latitude")) {
                    double lat = i.getDoubleExtra("latitude", 0);
                    double lon = i.getDoubleExtra("longitude", 0);
                    int speed = i.getIntExtra("speed_raw", 0);
                    int bearing = i.getIntExtra("bearing_raw", 0);
                    float accuracy = i.getFloatExtra("accuracy_raw", 0);
                    details.setText(String.format(java.util.Locale.US,
                        "纬度 %.8f\n经度 %.8f\n速度原始值 %d · 方向 %d°\n精度原始值 %.3f\n\n后台自动记录中",
                        lat, lon, speed, bearing, accuracy));
                }
            }
        };
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, new IntentFilter(AssistantService.ACTION_STATUS), Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, new IntentFilter(AssistantService.ACTION_STATUS));
        startHelper();
    }

    private void startServiceCompat(Intent i) {
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    private void startHelper() {
        Intent i = new Intent(this, AssistantService.class);
        startServiceCompat(i);
    }

    @Override protected void onResume() {
        super.onResume();
        getSharedPreferences("ui", 0).edit().putBoolean("tool_foreground", true).apply();
    }

    @Override protected void onPause() {
        getSharedPreferences("ui", 0).edit().putBoolean("tool_foreground", false).apply();
        super.onPause();
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(receiver); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
