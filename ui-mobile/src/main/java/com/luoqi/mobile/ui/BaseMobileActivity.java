package com.luoqi.mobile.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.util.DisplayMetrics;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.github.tvbox.osc.util.AppManager;
import com.luoqi.mobile.util.MobileFullscreenHost;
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

    @Override
    public Resources getResources() {
        Resources res = super.getResources();
        if (res != null && forceDefaultFontScale()) {
            enforceDefaultFontScale(res);
        }
        return res;
    }

    /** 子类返回 true 时，本 Activity 统一使用标准字体缩放（1.0），不随系统字体大小放大。 */
    protected boolean forceDefaultFontScale() {
        return false;
    }

    /**
     * 再次强制把本 Activity 的字体缩放锁定为 1.0。
     * 旋转、配置变更、AppCompat 重新包装主题上下文后，系统可能把系统字体缩放重新写回 Resources，
     * 因此除 attachBaseContext 外，在 getResources() / onConfigurationChanged / 窗口焦点恢复时都要兜底重置。
     */
    public void enforceDefaultFontScale() {
        if (!forceDefaultFontScale()) return;
        try {
            enforceDefaultFontScale(super.getResources());
        } catch (Throwable ignored) {
        }
    }

    private static void enforceDefaultFontScale(Resources res) {
        if (res == null) return;
        try {
            Configuration current = res.getConfiguration();
            if (current == null) return;
            DisplayMetrics dm = res.getDisplayMetrics();
            boolean fontScaled = Math.abs(current.fontScale - 1.0f) > 0.001f;
            boolean densityScaled = dm != null && Math.abs(dm.scaledDensity - dm.density) > 0.01f;
            if (fontScaled || densityScaled) {
                Configuration override = new Configuration(current);
                override.fontScale = 1.0f;
                if (dm != null) dm.scaledDensity = dm.density;
                res.updateConfiguration(override, dm);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 横竖屏切换/折叠屏展开等配置变化后，重新锁定标准字体缩放
        enforceDefaultFontScale();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // 系统锁屏解锁、下拉通知栏返回后重新获得焦点时，恢复单 Activity 沉浸全屏状态
        MobileFullscreenHost.onActivityWindowFocusChanged(this, hasFocus);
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
