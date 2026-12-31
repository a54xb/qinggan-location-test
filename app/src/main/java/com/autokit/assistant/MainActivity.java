package com.autokit.assistant;
import android.app.*;import android.content.*;import android.net.Uri;import android.os.*;import android.provider.Settings;import android.widget.*;
public class MainActivity extends Activity{
 LinearLayout box;TextView info;
 void button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setTextSize(20);b.setMinHeight(64);box.addView(b);b.setOnClickListener(v->r.run());}
 public void onCreate(Bundle b){super.onCreate(b);box=new LinearLayout(this);box.setPadding(20,16,20,16);box.setOrientation(1);ScrollView sc=new ScrollView(this);sc.addView(box);setContentView(sc);TextView t=new TextView(this);t.setText("CarPlay 辅助工具 0.1.0");t.setTextSize(26);box.addView(t);info=new TextView(this);info.setTextSize(19);info.setText("独立辅助程序\n状态：等待启动");box.addView(info);
 button("启动后台服务与悬浮按钮",()->startHelper());button("悬浮窗权限设置",()->{if(Build.VERSION.SDK_INT>=23)startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));});button("返回 AutoKit",()->openAutoKit());button("恢复悬浮按钮默认位置",()->getSharedPreferences("ui",0).edit().clear().apply());button("紧急隐藏悬浮按钮",()->sendBroadcast(new Intent("com.autokit.assistant.HIDE")));button("退出辅助服务",()->stopService(new Intent(this,AssistantService.class)));}
 void startHelper(){if(Build.VERSION.SDK_INT>=23&&!Settings.canDrawOverlays(this)){info.setText("请先授权悬浮窗权限");return;}Intent i=new Intent(this,AssistantService.class);if(Build.VERSION.SDK_INT>=26)startForegroundService(i);else startService(i);info.setText("已请求启动服务；定位状态以实际回调为准。");}
 void openAutoKit(){Intent i=getPackageManager().getLaunchIntentForPackage("cn.manstep.phonemirrorBox");if(i!=null)startActivity(i);else Toast.makeText(this,"未找到 AutoKit 启动入口",1).show();}
}