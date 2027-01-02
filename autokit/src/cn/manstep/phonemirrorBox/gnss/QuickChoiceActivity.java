package cn.manstep.phonemirrorBox.gnss;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Method;

public final class QuickChoiceActivity extends Activity {
    private static volatile boolean open;

    public static boolean isOpen() { return open; }
    private static volatile boolean open;

    public static boolean isOpen() {
        return open;
    }

    public static void launch(Context context) {
        open = true;
        hideSmallBall(context);
        try {
            Intent intent = new Intent(context, QuickChoiceActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(intent);
        } catch (Exception e) {
            open = false;
            showSmallBall(context);
        }
    }

    @Override protected void onCreate(Bundle state) {
        open = true;
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(36), dp(28), dp(36), dp(28));
        root.setBackgroundColor(Color.argb(238, 20, 20, 20));

        TextView title = new TextView(this);
        title.setText("快捷操作");
        title.setTextColor(Color.WHITE);
        title.setTextSize(32);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(80));
        titleParams.bottomMargin = dp(18);
        root.addView(title, titleParams);

        Button home = makeButton("返回桌面");
        LinearLayout.LayoutParams homeParams =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(104));
        homeParams.bottomMargin = dp(22);
        root.addView(home, homeParams);
        home.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_HOME);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                finish();
            }
        });

        Button open = makeButton("打开 AutoKit");
        root.addView(open, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(104)));
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                Intent intent = new Intent();
                intent.setComponent(new ComponentName(
                        getPackageName(), "cn.manstep.phonemirrorBox.MainActivity"));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK |
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT |
                        Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
                finish();
            }
        });

        setContentView(root);
    }

    private Button makeButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(30);
        button.setTextColor(Color.WHITE);
        button.setTypeface(null, Typeface.BOLD);
        button.setAllCaps(false);
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(38, 91, 145));
        background.setCornerRadius(dp(14));
        button.setBackgroundDrawable(background);
        return button;
    }

    @Override protected void onDestroy() {
        open = false;
        showSmallBall(this);
        super.onDestroy();
    }

    private static void hideSmallBall(Context context) {
        invokeFloatWindowManager(context, "j");
    }

    private static void showSmallBall(Context context) {
        invokeFloatWindowManager(context, "t");
    }

    private static void invokeFloatWindowManager(Context context, String methodName) {
        try {
            Class<?> type = Class.forName("cn.manstep.phonemirrorBox.floatwindow.e");
            Object manager = type.getMethod("g").invoke(null);
            Method method = type.getMethod(methodName, Context.class);
            method.invoke(manager, context);
        } catch (Throwable ignored) {
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
