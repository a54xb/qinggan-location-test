package com.autokit.assistant;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.View;
import android.widget.*;

public class MainActivity extends Activity {
    private TextView status, details;
    private BroadcastReceiver receiver;
    private void addButton(LinearLayout box, String text, View.OnClickListener click) {
        Button b = new Button(this); b.setText(text); b.setTextSize(18); b.setMinHeight(58); box.addView(b); b.setOnClickListener(click);
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(20,18,20,18); scroll.addView(box); setContentView(scroll);
        TextView title = new TextView(this); title.setText("CarPlay 辅助工具 0.2.0"); title.setTextSize(25); box.addView(title);
        status = new TextView(this); status.setTextSize(19); status.setPadding(0,18,0,10); status.setText("状态：尚未启动"); box.addView(status);
        details = new TextView(this); details.setTextSize(17); details.setText("等待原车青干定位回调"); box.addView(details);
        addButton(box,"启动定位监测与悬浮按钮",v->startHelper());
        addButton(box,"悬浮窗权限设置",v->{if(Build.VERSION.SDK_INT>=23) startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:"+getPackageName())));});
        addButton(box,"返回 AutoKit",v->{Intent i=getPackageManager().getLaunchIntentForPackage("cn.manstep.phonemirrorBox");if(i!=null)startActivity(i);else status.setText("未找到 AutoKit 启动入口");});
        addButton(box,"恢复悬浮按钮默认位置",v->sendServiceAction(AssistantService.ACTION_RESET_BUBBLE));
        addButton(box,"重新显示悬浮按钮",v->sendServiceAction(AssistantService.ACTION_SHOW_BUBBLE));
        addButton(box,"紧急隐藏悬浮按钮",v->sendServiceAction(AssistantService.ACTION_HIDE_BUBBLE));
        addButton(box,"停止后台监测",v->stopService(new Intent(this,AssistantService.class)));
        addButton(box,"关于数据单位",v->new android.app.AlertDialog.Builder(this).setTitle("原始数据说明").setMessage("速度与精度字段暂按原始值显示，尚未确认单位和换算比例；坐标保留服务输出值及原始坐标。当前版本只读取和记录，不向 AutoKit 或 CarPlay 注入定位。").setPositiveButton("知道了",null).show());
        receiver = new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){
            String s=i.getStringExtra("state"); if(s!=null) status.setText("状态："+s);
            if(i.hasExtra("latitude")) {
                double lat=i.getDoubleExtra("latitude",0), lon=i.getDoubleExtra("longitude",0);
                int speed=i.getIntExtra("speed_raw",0), bearing=i.getIntExtra("bearing_raw",0);
                float accuracy=i.getFloatExtra("accuracy_raw",0);
                details.setText(String.format(java.util.Locale.US,"纬度：%.8f\n经度：%.8f\n速度原始值：%d\n方向：%d°\n精度原始值：%.3f\n\n速度单位尚未确认；当前仅监测与记录。",lat,lon,speed,bearing,accuracy));
            }
        }};
        if(Build.VERSION.SDK_INT>=33) registerReceiver(receiver,new IntentFilter(AssistantService.ACTION_STATUS),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver,new IntentFilter(AssistantService.ACTION_STATUS));
    }
    private void sendServiceAction(String action) { Intent i=new Intent(this,AssistantService.class); i.setAction(action); if(Build.VERSION.SDK_INT>=26) startForegroundService(i); else startService(i); }
    private void startHelper() {
        Intent i=new Intent(this,AssistantService.class);
        if(Build.VERSION.SDK_INT>=26) startForegroundService(i); else startService(i);
        status.setText("状态：已请求启动，正在连接原车服务");
    }
    @Override protected void onDestroy(){try{unregisterReceiver(receiver);}catch(Exception ignored){}super.onDestroy();}
}
