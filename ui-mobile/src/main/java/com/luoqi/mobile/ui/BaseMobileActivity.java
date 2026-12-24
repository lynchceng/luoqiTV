package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.github.tvbox.osc.util.AppManager;
import com.luoqi.mobile.util.MobileTheme;

/**
 * 手机端 Activity 基类：注册到 core 的 AppManager，供 Spider 取当前 Activity / 屏幕方向、远程接口取播放信息使用。
 * 并在 attachBaseContext 阶段（早于 AppCompat 主题与资源解析）应用全局配色风格（浅色/深色），
 * 避免首次进入时 Activity 主题与控件资源取到不同的深浅色，出现深浅混串。
 */
public class BaseMobileActivity extends AppCompatActivity {
    @Override
    protected void attachBaseContext(Context newBase) {
        // 必须在 super.attachBaseContext 之前设置默认夜间模式，
        // 这样 AppCompat 在 attachBaseContext2 中会按正确的 uiMode 包装资源上下文。
        MobileTheme.apply();
        if (newBase != null && forceDefaultFontScale()) {
            try {
                // 全屏播放器等固定尺寸界面忽略系统超大字体缩放，避免横屏下文字被放大导致布局错乱、裁切
                Configuration override = new Configuration(newBase.getResources().getConfiguration());
                override.fontScale = 1.0f;
                newBase = newBase.createConfigurationContext(override);
            } catch (Throwable ignored) {
            }
        }
        super.attachBaseContext(newBase);
    }

    /** 子类返回 true 时，本 Activity 统一使用标准字体缩放（1.0），不随系统字体大小放大。 */
    protected boolean forceDefaultFontScale() {
        return false;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppManager.getInstance().addActivity(this);
    }

    @Override
    protected void onDestroy() {
        AppManager.getInstance().finishActivity(this);
        super.onDestroy();
    }
}
