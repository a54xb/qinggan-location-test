package com.qinggan.locationtest;

import android.app.Activity;
import android.os.Bundle;

public class AmapLaunchActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AmapAppLauncher.open(this);
        finish();
    }
}