package com.autokit.assistant;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

public class MainActivity extends Activity {
    private TextView status, details, alphaLabel;
    private BroadcastReceiver receiver;

    private void addButton(LinearLayout box, String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(19);
        b.setMinHeight(dp(64));
        b.setAllCaps(false);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        box.addView(b, lp);
        b.setOnClickListener(click);
    }

    private int dp(int n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(16), dp(18), dp(18));
        scroll.addView(box);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("CarPlay 辅助工具 0.3.0");
        title.setTextSize(27);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(title);

        status = new TextView(this);
        status.setTextSize(20);
        status.setPadding(0, dp(18), 0, dp(12));
        status.setText("状态：正在启动定位监测");
        box.addView(status);

        details = new TextView(this);
        details.setTextSize(18);
        details.setPadding(0, 0, 0, dp(14));
        details.setText("等待原车青干定位回调");
        box.addView(details);

        TextView settingTitle = new TextView(this);
        settingTitle.setText("悬浮按钮透明度");
        settingTitle.setTextSize(20);
        settingTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(settingTitle);

        alphaLabel = new TextView(this);
        alphaLabel.setTextSize(18);
        box.addView(alphaLabel);

        SeekBar alpha = new SeekBar(this);
        alpha.setMax(20);
        int saved = getSharedPreferences("ui", 0).getInt("alpha_percent", 60);
        saved = Math.max(60, Math.min(80, saved));
        alpha.setProgress(saved - 60);
        alphaLabel.setText("闲置透明度：" + saved + "%（触摸/拖动时 100%）");
        box.addView(alpha);
        alpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int value = 60 + progress;
                alphaLabel.setText("闲置透明度：" + value + "%（触摸/拖动时 100%）");
                getSharedPreferences("ui", 0).edit().putInt("alpha_percent", value).apply();
                Intent i = new Intent(MainActivity.this, AssistantService.class);
                i.setAction(AssistantService.ACTION_SET_ALPHA);
                i.putExtra(AssistantService.EXTRA_ALPHA, value);
                startServiceCompat(i);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        addButton(box, "启动 / 重新显示悬浮按钮", v -> {
            startHelper();
            sendServiceAction(AssistantService.ACTION_SHOW_BUBBLE);
        });
        addButton(box, "悬浮窗权限设置", v -> {
            if (Build.VERSION.SDK_INT >= 23) startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        });
        addButton(box, "返回 AutoKit", v -> returnToAutoKit());
        addButton(box, "关闭面板，继续使用 CarPlay", v -> finish());
        addButton(box, "打开辅助工具页面", v -> {
            Intent i = new Intent(MainActivity.this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        });
        addButton(box, "恢复悬浮按钮默认位置", v -> sendServiceAction(AssistantService.ACTION_RESET_BUBBLE));
        addButton(box, "重新显示悬浮按钮", v -> sendServiceAction(AssistantService.ACTION_SHOW_BUBBLE));
        addButton(box, "紧急隐藏悬浮按钮（后台记录继续）", v -> sendServiceAction(AssistantService.ACTION_HIDE_BUBBLE));
        addButton(box, "停止后台监测", v -> stopService(new Intent(this, AssistantService.class)));
        addButton(box, "关于定位数据", v -> new android.app.AlertDialog.Builder(this)
                .setTitle("原始数据说明")
                .setMessage("速度与精度字段暂按原始值显示，尚未确认单位和换算比例；坐标保留服务输出值及原始坐标。当前版本只读取和记录，不向 AutoKit 或 CarPlay 注入定位。")
                .setPositiveButton("知道了", null).show());

        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String s = i.getStringExtra("state");
                if (s != null) status.setText("状态：" + s);
                if (i.hasExtra("latitude")) {
                    double lat = i.getDoubleExtra("latitude", 0), lon = i.getDoubleExtra("longitude", 0);
                    int speed = i.getIntExtra("speed_raw", 0), bearing = i.getIntExtra("bearing_raw", 0);
                    float accuracy = i.getFloatExtra("accuracy_raw", 0);
                    details.setText(String.format(java.util.Locale.US,
                            "纬度：%.8f\n经度：%.8f\n速度原始值：%d\n方向：%d°\n精度原始值：%.3f\n\n速度单位尚未确认；当前仅监测与记录。",
                            lat, lon, speed, bearing, accuracy));
                }
            }
        };
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, new IntentFilter(AssistantService.ACTION_STATUS), Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, new IntentFilter(AssistantService.ACTION_STATUS));

        // 用户要求：打开应用后自动启动记录，不需要再手动点击“开始记录”
        startHelper();
    }

    private void startServiceCompat(Intent i) {
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    private void sendServiceAction(String action) {
        Intent i = new Intent(this, AssistantService.class);
        i.setAction(action);
        startServiceCompat(i);
    }

    private void startHelper() {
        Intent i = new Intent(this, AssistantService.class);
        startServiceCompat(i);
        status.setText("状态：已请求启动，正在连接原车服务");
    }

    private void returnToAutoKit() {
        Intent i = getPackageManager().getLaunchIntentForPackage("cn.manstep.phonemirrorBox");
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        } else {
            status.setText("未找到 AutoKit 启动入口；可关闭面板返回当前界面");
        }
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(receiver); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
