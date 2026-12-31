package com.qinggan.locationtest;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

public final class FloatingSwitchWindow {
    private final Context context;
    private final Runnable clickAction;
    private final WindowManager windowManager;
    private TextView button;
    private WindowManager.LayoutParams params;
    private boolean attached;

    public FloatingSwitchWindow(Context context, Runnable clickAction) {
        this.context = context.getApplicationContext();
        this.clickAction = clickAction;
        this.windowManager = (WindowManager) this.context.getSystemService(Context.WINDOW_SERVICE);
    }

    public String show() {
        if (attached) return "悬浮按钮已经存在";
        if (windowManager == null) return "失败：系统没有提供 WindowManager";
        button = new TextView(context);
        button.setText("切换");
        button.setTextColor(Color.WHITE);
        button.setTextSize(14);
        button.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xCC1769AA);
        bg.setStroke(2, 0xFFE5F2FF);
        button.setBackgroundDrawable(bg);

        params = new WindowManager.LayoutParams(
                dp(56), dp(56), WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = dp(12);
        params.y = dp(180);

        button.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX=e.getRawX(); downY=e.getRawY();
                        startX=params.x; startY=params.y; moved=false; return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx=e.getRawX()-downX, dy=e.getRawY()-downY;
                        if (Math.abs(dx)>dp(6) || Math.abs(dy)>dp(6)) moved=true;
                        if (moved) {
                            params.x=startX+(int)dx; params.y=startY+(int)dy;
                            try { windowManager.updateViewLayout(button,params); } catch(Exception ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved && clickAction!=null) clickAction.run();
                        return true;
                    case MotionEvent.ACTION_CANCEL: return true;
                }
                return true;
            }
        });
        try {
            windowManager.addView(button,params);
            attached=true;
            return "悬浮按钮已成功创建";
        } catch(Exception e) {
            button=null;
            attached=false;
            String detail=e.getMessage();
            return "悬浮窗创建失败：" + e.getClass().getSimpleName()
                    + (detail == null ? "" : "：" + detail);
        }
    }

    public void hide() {
        if (attached && button!=null && windowManager!=null) {
            try { windowManager.removeView(button); } catch(Exception ignored) {}
        }
        attached=false; button=null;
    }

    private int dp(float v) {
        return (int)(v*context.getResources().getDisplayMetrics().density+0.5f);
    }
}
