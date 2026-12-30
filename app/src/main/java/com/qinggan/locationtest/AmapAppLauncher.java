package com.qinggan.locationtest;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.widget.Toast;

public final class AmapAppLauncher {
    private AmapAppLauncher() {}

    public static boolean open(Context context) {
        PackageManager pm = context.getPackageManager();
        String ownPackage = context.getPackageName();
        Intent bestIntent = null;
        String bestPackage = null;

        try {
            for (ApplicationInfo app : pm.getInstalledApplications(0)) {
                if (app.packageName.equals(ownPackage)) continue;
                CharSequence label = pm.getApplicationLabel(app);
                String name = label == null ? "" : label.toString();
                if (!name.contains("高德") && !app.packageName.toLowerCase().contains("autonavi")) {
                    continue;
                }
                Intent launch = pm.getLaunchIntentForPackage(app.packageName);
                if (launch != null) {
                    bestIntent = launch;
                    bestPackage = app.packageName;
                    if (name.contains("高德地图")) break;
                }
            }
        } catch (Exception ignored) {
        }

        // Some car builds expose the navigation entry under this package.
        if (bestIntent == null) {
            bestIntent = pm.getLaunchIntentForPackage("com.autonavi.amapautoclone");
            if (bestIntent != null) bestPackage = "com.autonavi.amapautoclone";
        }

        if (bestIntent == null) {
            Toast.makeText(context, "未找到高德地图启动入口，请确认高德已安装且未被禁用", Toast.LENGTH_LONG).show();
            return false;
        }

        try {
            bestIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            context.startActivity(bestIntent);
            return true;
        } catch (Exception e) {
            Toast.makeText(context, "打开高德失败：" + e.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
            return false;
        }
    }
}