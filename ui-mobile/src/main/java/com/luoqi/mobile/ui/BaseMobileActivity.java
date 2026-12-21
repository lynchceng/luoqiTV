package com.luoqi.mobile.ui;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.github.tvbox.osc.util.AppManager;
import com.luoqi.mobile.util.MobileTheme;

/**
 * 手机端 Activity 基类：注册到 core 的 AppManager，供 Spider 取当前 Activity / 屏幕方向、远程接口取播放信息使用。
 * 同时在进程首次创建手机端页面时应用全局配色风格（浅色/深色）。
 */
public class BaseMobileActivity extends AppCompatActivity {
    private static boolean sThemeApplied = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        if (!sThemeApplied) {
            sThemeApplied = true;
            MobileTheme.apply();
        }
        super.onCreate(savedInstanceState);
        AppManager.getInstance().addActivity(this);
    }

    @Override
    protected void onDestroy() {
        AppManager.getInstance().finishActivity(this);
        super.onDestroy();
    }
}
