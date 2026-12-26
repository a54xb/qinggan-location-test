package com.qinggan.locationtest;

import android.app.Activity;
import android.os.Bundle;
import android.os.IBinder;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView status;
    private boolean connected = false;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            connected = true;
            status.setText(
                "连接成功！\n\n原车定位服务已响应。\nBinder：" +
                service.getClass().getName() +
                "\n\n下一步将测试定位回调。"
            );
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            connected = false;
            status.setText("原车定位服务连接断开");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 24, 24, 24);

        status = new TextView(this);
        status.setTextSize(18);
        status.setText("青干原车定位服务测试\n\n尚未连接");
        layout.addView(status);

        Button button = new Button(this);
        button.setText("连接原车定位服务");
        layout.addView(button);

        button.setOnClickListener(v -> {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(
                "com.qinggan.systemservice",
                "com.qinggan.systemservice.turnbyturn.TurnByTurnInfoService"
            ));

            boolean result = bindService(
                intent, connection, Context.BIND_AUTO_CREATE
            );

            status.setText(result
                ? "已发起连接，正在等待原车服务响应……"
                : "连接请求失败，请检查原车服务");
        });

        setContentView(layout);
    }

    @Override
    protected void onDestroy() {
        if (connected) {
            unbindService(connection);
        }
        super.onDestroy();
    }
}
