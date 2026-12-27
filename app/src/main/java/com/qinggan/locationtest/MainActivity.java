
package com.qinggan.locationtest;

import android.app.Activity;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {

    private TextView result;
    private LocationManager locationManager;
    private static final String TEST_PROVIDER = "qinggan_test";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        locationManager = (LocationManager)
                getSystemService(LOCATION_SERVICE);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 24, 24, 24);

        result = new TextView(this);
        result.setTextSize(18);
        result.setText("青干模拟定位检测\n\n点击下面按钮开始检测。");
        layout.addView(result);

        Button button = new Button(this);
        button.setText("开始检测模拟定位");
        layout.addView(button);

        setContentView(layout);

        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testMockLocation();
            }
        });
    }

    private void testMockLocation() {
        result.setText("正在检测，请稍候……");

        boolean created = false;

        try {
            // 清理上次可能遗留的测试提供者
            try {
                locationManager.removeTestProvider(TEST_PROVIDER);
            } catch (Exception ignored) {
            }

            // 创建独立测试定位源，不替换真实 GPS
            locationManager.addTestProvider(
                    TEST_PROVIDER,
                    false,
                    false,
                    false,
                    false,
                    true,
                    true,
                    true,
                    1,
                    1
            );

            created = true;

            locationManager.setTestProviderEnabled(
                    TEST_PROVIDER, true);

            // 写入一组固定测试坐标
            Location testLocation =
                    new Location(TEST_PROVIDER);

            testLocation.setLatitude(31.2304);
            testLocation.setLongitude(121.4737);
            testLocation.setAccuracy(10.0f);
            testLocation.setTime(
                    System.currentTimeMillis());
            testLocation.setElapsedRealtimeNanos(
                    SystemClock.elapsedRealtimeNanos());

            locationManager.setTestProviderLocation(
                    TEST_PROVIDER, testLocation);

            result.setText(
                    "检测成功！\n\n" +
                    "系统允许创建模拟定位源。\n\n" +
                    "测试纬度：31.2304\n" +
                    "测试经度：121.4737\n\n" +
                    "注意：这只是模拟定位权限测试，" +
                    "还没有接入青干实时定位，也没有接入高德。"
            );

        } catch (SecurityException e) {
            result.setText(
                    "检测失败：系统拒绝模拟定位权限。\n\n" +
                    "原因：当前应用没有获得系统模拟定位授权。\n\n" +
                    "错误：" + e.toString()
            );

        } catch (Exception e) {
            result.setText(
                    "检测出现异常：\n\n" + e.toString()
            );

        } finally {
            if (created) {
                try {
                    locationManager.removeTestProvider(
                            TEST_PROVIDER);
                } catch (Exception ignored) {
                }
            }
        }
    }
}
